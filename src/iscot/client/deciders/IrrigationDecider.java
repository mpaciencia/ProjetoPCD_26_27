package iscot.client.deciders;

import iscot.events.order.AreaIrrigationOrderEvent;
import iscot.events.sensor.GroundMoistureSensorEvent;

import iscot.events.sensor.SensorEvent;

import java.io.IOException;

public class IrrigationDecider extends DeciderBase {
    private boolean ultimaAtiva = false;

    public IrrigationDecider(String[] args) throws IOException {
        super(args);
    }

    @Override
    protected void handleSensorEvent(SensorEvent evento) throws IOException {
        if (!(evento instanceof GroundMoistureSensorEvent humidadeSolo)) {
            System.out.println("Evento ignorado pelo decisor de rega: " + evento);
            return;
        }

        final boolean ativa;
        final int duracao;

        if (humidadeSolo.getGroundMoisture() < 30) {
            ativa = true;
            duracao = 10;
        } else if (humidadeSolo.getGroundMoisture() >= 60) {
            ativa = false;
            duracao = 0;
        } else {
            // entre 30% e 60%, mantem o estado atual
            return;
        }

        if (ativa == ultimaAtiva) {
            return;
        }

        AreaIrrigationOrderEvent ordem = new AreaIrrigationOrderEvent(area, 1, duracao, ativa);

        sendOrder(ordem);
        ultimaAtiva = ativa;

        System.out.println("Ordem enviada: " + ordem);
    }

    public static void main(String[] args) {
        try {
            new IrrigationDecider(args).start();
        } catch (IllegalArgumentException e) {
        } catch (IOException e) {
            System.err.println("Erro ao ligar ou registar o decisor: " + e.getMessage());
            System.exit(1);
        }
    }
}
