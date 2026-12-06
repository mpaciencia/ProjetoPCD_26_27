package iscot.server;

import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.Event;
import iscot.events.order.HighLevelOrderEvent;
import iscot.events.sensor.SensorEvent;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.*;

/* Esta classe trata de escolher os destinatários e enviar-lhes os eventos, assim a logica de encaminhamento
fica fora da classe servidor */

public class EventRouter {
    private final Map<String, Subscriber> subscribers = new HashMap<>();
    private final Map<QueueKey, TopicQueue> queues = new HashMap<>();

    public synchronized void register(String deviceId, Type type, Areas area, Socket socket, ObjectOutputStream output) {
        subscribers.put(deviceId, new Subscriber(deviceId, type, area, socket, output));
    }

    public synchronized void unregister(String deviceId) {
        subscribers.remove(deviceId);
    }

    public void route(Event event) {
        QueueKey key = queueKeyFor(event);

        if (key == null) {
            System.err.println("Evento sem tópico válido: " + event);
            return;
        }

        TopicQueue queue;

        synchronized (this) {
            queue = queues.get(key);
            if (queue == null) {
                queue = new TopicQueue(key);
                queues.put(key, queue);
                queue.start();
            }
        }
        queue.add(event);
    }

    private QueueKey queueKeyFor(Event event) {
        if (event instanceof SensorEvent && event.getType() == Type.SENSOR) {
            return new QueueKey(Type.SENSOR, event.getArea());
        }

        if (event instanceof HighLevelOrderEvent && event.getType() == Type.DECIDER) {
            return new QueueKey(Type.DECIDER, event.getArea());
        }

        return null;
    }

    private void dispatch(Event event) {
        List<Subscriber> destinations = findDestinations(event);

        if (destinations.isEmpty()) {
            System.out.println("Evento descartado: não há subs para " + event);
        }

        for (Subscriber subs : destinations) {
            try {
                subs.send(event);
            } catch (IOException e) {
                System.err.println("Falha ao encaminhar evento para " + subs.deviceId + ": " + e.getMessage());

                unregister(subs.deviceId);

                try {
                    subs.socket.close();
                } catch (IOException closeError) {
                    System.err.println("Falha ao fechar a ligação de " + subs.deviceId + ": " + closeError.getMessage());
                }
            }
        }
    }

    private synchronized List<Subscriber> findDestinations(Event event){
        List<Subscriber> destinations = new ArrayList<>();

        for(Subscriber subscriber : subscribers.values()){
            if (subscriber.area != event.getArea())
                continue;

            if (event instanceof SensorEvent && subscriber.type == Type.DECIDER)
                destinations.add(subscriber);
            else if (event instanceof HighLevelOrderEvent && subscriber.type == Type.ACTUATOR)
                destinations.add(subscriber);
        }
        return destinations;
    }

    private final class TopicQueue {
        private final List<Event> events = new ArrayList<>();
        private final Thread dispatcher;

        private TopicQueue(QueueKey key) {
            this.dispatcher = new Thread(this::dispatchLoop, "despachante-" + key.topic + "-" + key.area);
        }

        private void start() {
            dispatcher.start();
        }

        private synchronized void add(Event event) {
            events.add(event);
            notifyAll();
        }

        private void dispatchLoop() {
            while (true) {
                Event nextEvent;

                synchronized (this) {
                    while (events.isEmpty()) {
                        try {
                            wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    nextEvent = events.get(0);
                }

                // a entrega acontece fora do monitor da fila
                dispatch(nextEvent);

                synchronized (this) {
                    if (!events.isEmpty() && events.get(0) == nextEvent)
                        events.remove(0);
                }
            }
        }
    }

    private static final class QueueKey {
        private final Type topic;
        private final Areas area;

        private QueueKey(Type topic, Areas area) {
            this.topic = topic;
            this.area = area;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other)
                return true;

            if (!(other instanceof QueueKey key))
                return false;

            return topic == key.topic && area == key.area;
        }

        @Override
        public int hashCode() {
            return 31 * topic.hashCode() + area.hashCode();
        }
    }

    private static final class Subscriber {
    private final String deviceId;
    private final Type type;
    private final Areas area;
    private final Socket socket;
    private final ObjectOutputStream output;

    private Subscriber(String deviceId, Type type, Areas area, Socket socket, ObjectOutputStream output) {
        this.deviceId = deviceId;
        this.type = type;
        this.area = area;
        this.socket = socket;
        this.output = output;
    }

    private synchronized void send(Event event) throws IOException {
        output.writeObject(event);
        output.flush();
        output.reset();
        }
    }
}
