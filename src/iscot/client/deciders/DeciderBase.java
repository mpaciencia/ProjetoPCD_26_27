package iscot.client.deciders;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.Event;
import iscot.events.sensor.SensorEvent;

import java.io.IOException;

// parte comum a todos os decisores: ligar ao servidor, receber leituras e enviar ordens
// cada subclasse só define o q fazer com a leitura (handleSensorEvent)
public abstract class DeciderBase {
    protected final Areas area;
    private final ServerConnection connection;

    protected DeciderBase(String[] args) throws IOException {
        ClientArgs config = ClientArgs.parseOrExit(args, Type.DECIDER);
        this.area = config.getArea();
        this.connection = new ServerConnection(config);

        System.out.println("Decisor registado com ID: " + connection.getDeviceId());
    }

    protected abstract void handleSensorEvent(SensorEvent evento) throws IOException;

    protected final void sendOrder(Event ordem) throws IOException {
        connection.sendEvent(ordem);
    }

    // ciclo principal, corre na thread main (decisores nao têm janela)
    // termina qd a ligação ao servidor fecha
    public final void start() {
        try {
            while(true) {
                Event evento = connection.receiveEvent();

                if (evento instanceof SensorEvent sensorEvent) {
                    if (sensorEvent.getArea() == area) {
                        handleSensorEvent(sensorEvent);
                    } else {
                        System.err.println("Evento de outra área ignorado: " + sensorEvent);
                    }
                } else {
                    System.err.println("Evento que não é de sensor ignorado: " + evento);
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            System.err.println("Ligação ao servidor terminada: " + e.getMessage());
        } finally {
            try {
                connection.close();
            } catch (IOException e) {
                System.err.println("Erro ao fechar a ligação: " + e.getMessage());
            }
        }
    }

}
