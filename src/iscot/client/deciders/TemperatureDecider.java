package iscot.client.deciders;

import iscot.enums.AirConditioningMode;
import iscot.events.order.AreaTemperatureOrderEvent;
import iscot.events.sensor.SensorEvent;
import iscot.events.sensor.TemperatureSensorEvent;

import java.io.IOException;

public class TemperatureDecider extends DeciderBase {
    private AirConditioningMode ultimoModo;
    private double ultimaTemperatura = Double.NaN;

    public TemperatureDecider(String[] args) throws IOException {
        super(args);
    }

    @Override
    protected void handleSensorEvent(SensorEvent evento) throws IOException {
        if (!(evento instanceof TemperatureSensorEvent temperaturaEvento)) {
            System.out.println("Evento ignorado pelo decisor de temperatura: " + evento);
            return;
        }

        double temperatura = temperaturaEvento.getTemperature();

        final AirConditioningMode modo;
        final double temperaturaAlvo;

        if (temperatura > 26) {
            modo = AirConditioningMode.Frio;
            temperaturaAlvo = 24;
        } else if (temperatura < 18) {
            modo = AirConditioningMode.Aquecimento;
            temperaturaAlvo = 21;
        } else {
            modo = AirConditioningMode.Desligado;
            temperaturaAlvo = 22;
        }

        if (modo == ultimoModo && Double.compare(temperaturaAlvo, ultimaTemperatura) == 0) {
            return;
        }

        AreaTemperatureOrderEvent ordem = new AreaTemperatureOrderEvent(area, modo, temperaturaAlvo);

        sendOrder(ordem);
        ultimoModo = modo;
        ultimaTemperatura = temperaturaAlvo;

        System.out.println("Ordem enviada: " + ordem);
    }

    public static void main(String[] args) {
        try {
            new TemperatureDecider(args).start();
        } catch (IllegalArgumentException e) {
        } catch (IOException e) {
            System.err.println("Erro ao ligar ou registar o decisor: " + e.getMessage());
            System.exit(1);
        }
    }
}
