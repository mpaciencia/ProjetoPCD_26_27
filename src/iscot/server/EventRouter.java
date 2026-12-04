package iscot.server;

import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.Event;
import iscot.events.order.HighLevelOrderEvent;
import iscot.events.sensor.SensorEvent;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/* Esta classe trata de escolher os destinatários e enviar-lhes os eventos, assim a logica de encaminhamento
fica fora da classe servidor */

public class EventRouter {
    private final Map<String, Subscriber> subscribers = new HashMap<>();

    public synchronized void register(String deviceId, Type type, Areas area, Socket socket,
            ObjectOutputStream output) {
        subscribers.put(deviceId, new Subscriber(deviceId, type, area, socket, output));
    }

    public synchronized void unregister(String deviceId) {
        subscribers.remove(deviceId);
    }

    public void route(Event event) {
        List<Subscriber> destinations = findDestinations(event);

        for(Subscriber subscriber : destinations){
            try {
                subscriber.send(event);
            } catch (IOException e){
                System.err.println("Falha ao encaminhar evento para " + subscriber.deviceId + ": " + e.getMessage());

                unregister(subscriber.deviceId);

                try {
                    subscriber.socket.close();
                } catch (IOException closeError){
                    System.err.println("Falha ao fechar a ligação de " + subscriber.deviceId + ": " + closeError.getMessage());
                }
            }
        }
    }

    private synchronized List<Subscriber> findDestinations(Event event){
        List<Subscriber> destinations = new ArrayList<>();

        for(Subscriber subscriber : subscribers.values()){
            if(isDestination(subscriber, event)){
                destinations.add(subscriber);
            }
        }
        return destinations;
    }

    private boolean isDestination(Subscriber subscriber, Event event){
        if(subscriber.area != event.getArea()){
            return false;
        }
        if(event instanceof SensorEvent && event.getType() == Type.SENSOR){
            return subscriber.type == Type.DECIDER;
        }

        if(event instanceof HighLevelOrderEvent && event.getType() == Type.DECIDER){
            return subscriber.type == Type.ACTUATOR;
        }
        return false;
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
