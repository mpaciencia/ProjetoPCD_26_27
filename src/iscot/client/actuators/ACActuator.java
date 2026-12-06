package iscot.client.actuators;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.client.gui.ACIcon;
import iscot.enums.AirConditioningMode;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.order.AreaTemperatureOrderEvent;
import iscot.events.order.AreaVentilationOrderEvent;
import iscot.events.Event;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class ACActuator {
    // guardar se a ultima ordem de ventilacao foi ligar porque o AC pode nao conseguir ventilar logo se estiver
    // a aquecer/arrefecer
    private static boolean ventilacaoPedida = false;

    public static void main(String[] args) {
        final ClientArgs config;

        try {
            config = ClientArgs.parseOrExit(args, Type.ACTUATOR);
        } catch (IllegalArgumentException e) {
            return;
        }

        Areas area = config.getArea();

        final ServerConnection connection;

        try {
            connection = new ServerConnection(config);
            System.out.println("AC registado com ID: " + connection.getDeviceId());
        } catch (IOException e) {
            System.err.println("Error ao ligar ou registar o servidor: " + e.getMessage());
            System.exit(1);
            return;
        }

        JFrame janela = new JFrame("Ar condicionado em " + area);
        janela.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        janela.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                try {
                    connection.close();
                } catch (IOException ex) {
                    System.err.println("Erro ao fechar a ligação: " + ex.getMessage());
                }
            }
        });

        ACIcon arCondicionado = new ACIcon();
        JLabel estado = new JLabel("Modo: Desligado", SwingConstants.CENTER);

        DefaultListModel<String> historico = new DefaultListModel<>();
        JList<String> listaHistorico = new JList<>(historico);
        JScrollPane historicoScroll = new JScrollPane(listaHistorico);
        historicoScroll.setBorder(BorderFactory.createTitledBorder("Histórico"));

        JPanel painel = new JPanel(new BorderLayout());
        painel.add(arCondicionado, BorderLayout.CENTER);

        JPanel painelEstado = new JPanel(new BorderLayout());
        painelEstado.add(estado, BorderLayout.NORTH);
        painelEstado.add(historicoScroll, BorderLayout.CENTER);
        painel.add(painelEstado, BorderLayout.SOUTH);

        janela.setContentPane(painel);
        janela.pack();
        janela.setLocationRelativeTo(null);

        janela.setVisible(true);

        Thread leitor = new Thread(() -> {
            try {
                while (true) {
                    //bloqueia aqui até o servidor enviar um evento
                    Event evento = connection.receiveEvent();
                    // ordem de temperatura (Frio, Aquecimento ou Desligado)
                    if (evento instanceof AreaTemperatureOrderEvent ordem) {
                        SwingUtilities.invokeLater(() -> {
                            System.out.println("Ordem recebida: " + ordem);
                            AirConditioningMode modo = ordem.getModo();
                            
                            // já não é preciso aquecer/arrefecer, mas o ar continua
                            // húmido: em vez de desligar, passa a ventilar
                            if (modo == AirConditioningMode.Desligado && ventilacaoPedida) {
                                modo = AirConditioningMode.Ventilação;
                            }

                            aplicarModo(arCondicionado, estado, historico, modo, ordem.getTemperatura());
                        });
                    //ordem de ventilação (ligar ou desligar)
                    } else if (evento instanceof AreaVentilationOrderEvent ordem) {
                        SwingUtilities.invokeLater(() -> {
                            System.out.println("Ordem recebida: " + ordem);

                            ventilacaoPedida = ordem.isLigado();
                            // aquecer/arrefecer tem prioridade sobre ventilar
                            if (usaTemperatura(arCondicionado.getModo())) {
                                System.out.println("Ventilação não aplicada | Modo atual: " + arCondicionado.getModo());
                                return;
                            }

                            AirConditioningMode modo = ordem.isLigado()
                                    ? AirConditioningMode.Ventilação
                                    : AirConditioningMode.Desligado;

                            aplicarModo(arCondicionado, estado, historico, modo, arCondicionado.getTemperatura());
                        });
                    } else {
                        System.out.println("Evento ignorado pelo atuador de AC: " + evento);
                    }
                }
            } catch (IOException | ClassNotFoundException e) {
                SwingUtilities.invokeLater(() -> {
                    if (janela.isDisplayable()) {
                        JOptionPane.showMessageDialog(janela, "A ligação ao servidor foi terminada: " + e.getMessage(),
                                "Ligação perdida", JOptionPane.ERROR_MESSAGE);
                        janela.dispose();
                        System.err.println("Ligação ao servidor terminada: " + e.getMessage());
                    }
                });
            }
        }, "leitor-ordens-ac");

        leitor.start();
    }
    // Só frio e aquecimento tem temperatura alvo, serve tambem para saber se o AC esta ocupado e nao pode ventilar
    private static boolean usaTemperatura(AirConditioningMode modo) {
        return modo == AirConditioningMode.Frio || modo == AirConditioningMode.Aquecimento;
    }
    // muda o ac para o modo indicado, atualiza icon texto e hisorico
    private static void aplicarModo(ACIcon arCondicionado, JLabel estado, DefaultListModel<String> historico, AirConditioningMode modo, double temperatura) {
        boolean mesmaTemperatura = !usaTemperatura(modo) || arCondicionado.getTemperatura() == temperatura;

        // nada mudou, logo não há ação a registar no histórico
        if (modo == arCondicionado.getModo() && mesmaTemperatura) {
            return;
        }

        String descricao = "modo " + modo;
        if (usaTemperatura(modo)) {
            arCondicionado.setTemperatura(temperatura);
            descricao += " a " + temperatura + "ºC";
        }
        arCondicionado.setModo(modo);

        estado.setText("Estado: " + descricao);

        String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        historico.addElement("Ar condicionado em " + descricao + " - " + timestamp);
    }
}
