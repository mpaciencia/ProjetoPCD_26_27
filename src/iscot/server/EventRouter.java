package iscot.server;

import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.Event;
import iscot.events.order.HighLevelOrderEvent;
import iscot.events.sensor.SensorEvent;
import iscot.sync.ModifiedCountdownLatch;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.*;

// regista cliente e encaminha os eventos recebidos pelo server aos clientes certos
// threads usadas aqui:
// - 1 despachante por fila (topico + area): tira um evento de cada vez e espera que seja consumido
// - 1 escritora por decisor/atuador: escreve os eventos no socket desse cliente
// percurso: route -> TopicQueue -> dispatch -> Delivery na fila de cada sub -> writerLoop -> socket

public class EventRouter {
    // os dois mapas são partilhados por várias threads, por isso só se mexe neles dentro de synchronized
    private final Map<String, Subscriber> subscribers = new HashMap<>();
    private final Map<QueueKey, TopicQueue> queues = new HashMap<>();

    // tempo max de espera pelo consumo de um evento, p um cliente lento nao bloquear a fila para sempre
    private static final int CONSUMPTION_TIMEOUT_MS = 5_000;

    // regista clinte
    public void register(String deviceId, Type type, Areas area, Socket socket, ObjectOutputStream output) {
        Subscriber subscriber = new Subscriber(this, deviceId, type, area, socket, output);

        synchronized (this) {
            subscribers.put(deviceId, subscriber);
        }

        // sensores só publicam, nao recebem nada, logo nao precisam de escritora
        if (type == Type.DECIDER || type == Type.ACTUATOR)
            subscriber.startWriter();
    }

    // pode ser chamado 2 vezes pelo mesmo cliente (handleClient e escritora)
    // na segunda o remove devolve null e nao acontece nada
    public void unregister(String deviceId) {
        Subscriber removed;

        synchronized (this) {
            removed = subscribers.remove(deviceId);
        }

        if (removed != null)
            removed.stopWriter();
    }

    // mete evento na fila fifo correspondente ao seu topico e area
    public void route(Event event) {
        QueueKey key = queueKeyFor(event);

        if (key == null) {
            System.err.println("Evento sem tópico válido: " + event);
            return;
        }

        TopicQueue queue;

        synchronized (this) {      // encontra fila existente ou cria
            queue = queues.get(key);
            if (queue == null) {
                queue = new TopicQueue(key);
                queues.put(key, queue);
                queue.start();
            }
        }
        // fora do lock do router: a fila tem o seu proprio lock
        queue.add(event);
    }

    // converte tipo e area do evento na chave da fila q deve transportar
    private QueueKey queueKeyFor(Event event) {
        if (event instanceof SensorEvent && event.getType() == Type.SENSOR) {
            return new QueueKey(Type.SENSOR, event.getArea());
        }

        if (event instanceof HighLevelOrderEvent && event.getType() == Type.DECIDER) {
            return new QueueKey(Type.DECIDER, event.getArea());
        }

        return null;
    }

    // entrega evento aos subs atuais e espera pelas escritas
    // corre na thread despachante da fila
    // "consumido" = escrito no socket do cliente (ou falhou/cancelado).
    private void dispatch(Event event) {
        List<Subscriber> destinations = findDestinations(event);

        if (destinations.isEmpty()) {
            System.out.println("Evento descartado: não há subs para " + event);
            return;
        }

        // um latch novo por evento, com o contador igual ao nº de clientes que o vão receber
        ModifiedCountdownLatch latch = new ModifiedCountdownLatch(destinations.size());

        List<Delivery> deliveries = new ArrayList<>();

        // cada sub recebe uma entrega na sua fila privada
        for (Subscriber subs : destinations) {
            Delivery delivery = new Delivery(event, latch);
            deliveries.add(delivery);
            subs.enqueue(delivery);
        }

        try {
            latch.await(CONSUMPTION_TIMEOUT_MS); //espera todos escreverem evento

            // se ainda ha entregas por concluir, o await terminou por timeout
            int emFalta = 0;
            for (Delivery delivery : deliveries) {
                if(!delivery.isCompleted())
                    emFalta++;
            }
            if(emFalta > 0){
                System.err.println("Timeout no evento " + event.getEventId() + ": " + emFalta + " de " + deliveries.size() + " clientes não o consumiram");
            }
        } catch (InterruptedException e) {
            // cancela oq ainda n comecou e deixa fila avançar
            System.err.println("Espera pela entrega interrompida");
        } finally {
            // dps do timeout cancela entregas ainda pendentes
            for (Delivery delivery : deliveries)
                delivery.cancelIfNotStarted();
        }
    }

    // SENSOR vai p decisores e ordens vao p atuadores, sempre da mesma area
    // devolve uma lista nova, assim nao ficamos com o lock do router durante a entrega
    // o router nao distingue luz, rega, etc: cada cliente ignora os eventos que nao lhe interessam
    private synchronized List<Subscriber> findDestinations(Event event) {
        List<Subscriber> destinations = new ArrayList<>();

        for (Subscriber subscriber : subscribers.values()) {
            if (subscriber.area != event.getArea())
                continue;

            if (event instanceof SensorEvent && subscriber.type == Type.DECIDER)
                destinations.add(subscriber);
            else if (event instanceof HighLevelOrderEvent && subscriber.type == Type.ACTUATOR)
                destinations.add(subscriber);
        }
        return destinations;
    }

    // fila fifo independente p um topico e uma area
    // a sua thread despachante trata um evento de cada vez
    private final class TopicQueue {
        private final List<Event> events = new ArrayList<>();
        private final Thread dispatcher;

        private TopicQueue(QueueKey key) {
            this.dispatcher = new Thread(this::dispatchLoop, "despachante-" + key.topic + "-" + key.area);
        }

        private void start() {
            dispatcher.start();
        }

        // chamado pela thread do cliente q publicou; acorda a despachante se estiver à espera
        private synchronized void add(Event event) {
            events.add(event);
            notifyAll();
        }

        private void dispatchLoop() {
            while (true) {
                Event nextEvent;

                synchronized (this) {
                    // while e nao if: ao acordar volta a confirmar que ha mesmo eventos
                    while (events.isEmpty()) {
                        try {
                            wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    // só espreita a cabeça, o evento fica na fila ate ser consumido
                    nextEvent = events.get(0);
                }

                // a entrega acontece fora do monitor da fila
                // assim podem continuar a entrar eventos enquanto este é entregue
                dispatch(nextEvent);

                synchronized (this) {
                    // já foi consumido ou deu timeout: sai da fila e avança p o proximo
                    if (!events.isEmpty() && events.get(0) == nextEvent)
                        events.remove(0);
                }
            }
        }
    }

    // identifica uma fila pelo topico e pela area
    private static final class QueueKey {
        private final Type topic;
        private final Areas area;

        private QueueKey(Type topic, Areas area) {
            this.topic = topic;
            this.area = area;
        }

        // equals e hashCode sao precisos p o HashMap encontrar a fila certa com uma chave nova igual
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

    // tentativa de entregar evento a sub
    // é partilhada pela despachante e pela escritora, por isso os metodos usam synchronized
    // garante que cada cliente só desconta uma vez no latch
    private static final class Delivery {
        private final Event event;
        private final ModifiedCountdownLatch latch;
        private boolean started;
        private boolean completed;
        private boolean cancelled;

        private Delivery(Event event, ModifiedCountdownLatch latch) {
            this.event = event;
            this.latch = latch;
        }

        private Event getEvent() {
            return event;
        }
        private synchronized boolean isCompleted(){
            return completed;
        }
        // a escritora chama antes de enviar; false = ja foi cancelada, é p saltar
        private synchronized boolean start() {
            if (cancelled || completed)
                return false;

            started = true;
            return true;
        }

        // chamado no fim do envio, tenha corrido bem ou mal
        private void finish() {
            boolean mustCountDown;

            synchronized (this) {
                mustCountDown = !completed;

                if (mustCountDown)
                    completed = true;

                if (mustCountDown)
                    latch.countdown();
            }
        }

        // usado no timeout ou qd o cliente sai
        // se o envio ja começou nao se cancela, pq o objeto pode estar a meio de ser escrito
        private void cancelIfNotStarted() {
            boolean mustCountDown = false;

            synchronized (this) {
                if (!started && !completed) {
                    cancelled = true;
                    completed = true;
                    mustCountDown = true;
                }

                if (mustCountDown)
                    latch.countdown();
            }
        }
    }

    // cliente registado. Decisores e atuadores têm uma fila privada e uma thread escritora
    // assim um cliente lento nao atrasa o envio aos outros, e só uma thread escreve no seu stream
    private static final class Subscriber {
        private final EventRouter router;
        private final String deviceId;
        private final Type type;
        private final Areas area;
        private final Socket socket;
        private final ObjectOutputStream output;

        private final List<Delivery> pending = new ArrayList<>();

        private boolean active = true;
        private Thread writerThread;

        private Subscriber(EventRouter router, String deviceId, Type type, Areas area, Socket socket, ObjectOutputStream output) {
            this.router = router;
            this.deviceId = deviceId;
            this.type = type;
            this.area = area;
            this.socket = socket;
            this.output = output;
        }

        private void startWriter() {
            writerThread = new Thread(this::writerLoop, "escritora-" + deviceId);
            writerThread.start();
        }

        // mete a entrega na fila do cliente; se ele ja saiu, cancela logo p nao prender o latch
        private void enqueue(Delivery delivery) {
            boolean accepted;

            synchronized (this) {
                accepted = active;

                if (accepted) {
                    pending.add(delivery);
                    notifyAll();
                }
            }
            if (!accepted)
                delivery.cancelIfNotStarted();
        }

        // espera por uma entrega; devolve null qd o cliente foi desligado
        private synchronized Delivery takeNext() throws InterruptedException {
            while (active && pending.isEmpty())
                wait();

            if (!active)
                return null;

            return pending.remove(0);
        }

        private void writerLoop() {
            while (true) {
                Delivery delivery;

                try {
                    delivery = takeNext();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }

                if (delivery == null)
                    return;

                if (!delivery.start())
                    continue;

                try {
                    send(delivery.getEvent());
                } catch (IOException e) {
                    System.err.println("Falha ao encaminhar evento para " + deviceId + ": " + e.getMessage());

                    // ligação perdida: tira o cliente do router, o que tambem faz terminar este ciclo (active = false)
                    router.unregister(deviceId);

                    try {
                        socket.close();
                    } catch (IOException closeError) {
                        System.err.println("Falha ao fechar a ligação de " + deviceId + ": " + closeError.getMessage());
                    }
                } finally {
                    // no finally p descontar sempre no latch, mesmo se o envio falhou
                    delivery.finish();
                }
            }
        }

        // acorda a escritora p ela terminar e cancela as entregas que ficaram por fazer
        private void stopWriter() {
            List<Delivery> toCancel;

            synchronized (this) {
                active = false;
                toCancel = new ArrayList<>(pending);
                pending.clear();
                notifyAll();
            }

            for (Delivery delivery : toCancel)
                delivery.cancelIfNotStarted();
        }

        private void send(Event event) throws IOException {
            output.writeObject(event);
            output.flush();
            // limpa a cache do stream, senao guardava referencias a todos os eventos ja enviados
            output.reset();
        }
    }
}
