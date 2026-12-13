package iscot.client.deciders;

import iscot.enums.AirConditioningMode;
import iscot.events.order.AreaTemperatureOrderEvent;
import iscot.events.sensor.SensorEvent;
import iscot.events.sensor.TemperatureSensorEvent;

import java.io.IOException;

// temperatura -> ordem p o AC (frio, aquecimento ou desligado)
public class TemperatureDecider extends DeciderBase {
    // último modo decidido; serve para continuar até à temperatura alvo, não para evitar ordens repetidas
    private AirConditioningMode modoAtual = AirConditioningMode.Desligado;

    public TemperatureDecider(String[] args) throws IOException {
        super(args);
    }

    @Override
    protected void handleSensorEvent(SensorEvent evento) throws IOException {
        // o servidor envia todas as leituras da area, aqui ficamos só com as que interessam
        if (!(evento instanceof TemperatureSensorEvent temperaturaEvento)) {
            System.out.println("Evento ignorado pelo decisor de temperatura: " + evento);
            return;
        }

        double temperatura = temperaturaEvento.getTemperature();

        final AirConditioningMode modo;
        final double temperaturaAlvo;

        // liga o frio acima de 26 e só o desliga quando chega a 24;
        // liga o aquecimento abaixo de 18 e só o desliga quando chega a 21
        if (temperatura > 26 || (modoAtual == AirConditioningMode.Frio && temperatura > 24)) {
            modo = AirConditioningMode.Frio;
            temperaturaAlvo = 24;
        } else if (temperatura < 18 || (modoAtual == AirConditioningMode.Aquecimento && temperatura < 21)) {
            modo = AirConditioningMode.Aquecimento;
            temperaturaAlvo = 21;
        } else {
            modo = AirConditioningMode.Desligado;
            temperaturaAlvo = 22;
        }

        AreaTemperatureOrderEvent ordem = new AreaTemperatureOrderEvent(area, modo, temperaturaAlvo);

        sendOrder(ordem);
        modoAtual = modo;

        System.out.println("Ordem enviada: " + ordem);
    }

    public static void main(String[] args) {
        try {
            new TemperatureDecider(args).start();
        // argumentos invalidos: o erro ja foi mostrado no ClientArgs
        } catch (IllegalArgumentException e) {
        } catch (IOException e) {
            System.err.println("Erro ao ligar ou registar o decisor: " + e.getMessage());
            System.exit(1);
        }
    }
}
