package iscot.client.deciders;

import iscot.events.order.AreaLightingOrderEvent;
import iscot.events.sensor.SensorEvent;
import iscot.events.sensor.LightSensorEvent;

import java.io.IOException;

// luminosidade -> ordem de luz: abaixo de 30 liga a 80%, a partir de 50 desliga
public class LightingDecider extends DeciderBase {

    public LightingDecider(String[] args) throws IOException {
        super(args);
    }

    @Override
    protected void handleSensorEvent(SensorEvent evento) throws IOException {
        // o servidor envia todas as leituras da area, aqui ficamos só com as que interessam
        if (!(evento instanceof LightSensorEvent luz)) {
            System.out.println("Evento ignorado pelo decisor de iluminação: " + evento);
            return;
        }

        final boolean ligada;
        final int intensidade;

        if (luz.getLight() < 30) {
            ligada = true;
            intensidade = 80;
        } else if (luz.getLight() >= 50) {
            ligada = false;
            intensidade = 0;
        } else {
            // entre 30 e 50, mantem o estado atual
            return;
        }

        AreaLightingOrderEvent ordem = new AreaLightingOrderEvent(area, ligada, intensidade);

        sendOrder(ordem);

        System.out.println("Ordem enviada: " + ordem);
    }

    public static void main(String[] args) {
        try {
            new LightingDecider(args).start();
        // argumentos invalidos: o erro ja foi mostrado no ClientArgs
        } catch (IllegalArgumentException e) {
        } catch (IOException e) {
            System.err.println("Erro ao ligar ou registar o decisor: " + e.getMessage());
            System.exit(1);
        }
    }
}
