package iscot.client.deciders;

import iscot.events.order.AreaVentilationOrderEvent;
import iscot.events.sensor.HumiditySensorEvent;
import iscot.events.sensor.SensorEvent;

import java.io.IOException;

// humidade do ar -> ordem de ventilação: acima de 70 liga, ate 60 desliga
public class VentilationDecider extends DeciderBase {

    public VentilationDecider(String[] args) throws IOException {
        super(args);
    }

    @Override
    protected void handleSensorEvent(SensorEvent evento) throws IOException {
        // o servidor envia todas as leituras da area, aqui ficamos só com as que interessam
        if (!(evento instanceof HumiditySensorEvent humidade)) {
            System.out.println("Evento ignorado pelo decisor de ventilação: " + evento);
            return;
        }

        final boolean ligada;

        if (humidade.getHumidity() > 70) {
            ligada = true;
        } else if (humidade.getHumidity() <= 60) {
            ligada = false;
        } else {
            // entre 60 e 70, mantem o estado atual
            return;
        }

        AreaVentilationOrderEvent ordem = new AreaVentilationOrderEvent(area, ligada);

        sendOrder(ordem);

        System.out.println("Ordem enviada: " + ordem);
    }

    public static void main(String[] args) {
        try {
            new VentilationDecider(args).start();
        // argumentos invalidos: o erro ja foi mostrado no ClientArgs
        } catch (IllegalArgumentException e) {
        } catch (IOException e) {
            System.err.println("Erro ao ligar ou registar o decisor: " + e.getMessage());
            System.exit(1);
        }
    }
}
