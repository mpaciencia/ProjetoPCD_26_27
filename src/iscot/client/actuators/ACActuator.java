package iscot.client.actuators;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.client.gui.ACIcon;
import iscot.enums.AirConditioningMode;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.order.AreaTemperatureOrderEvent;
import iscot.events.Event;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class ACActuator {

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
                    Event evento = connection.receiveEvent();

                    if (evento instanceof AreaTemperatureOrderEvent ordem) {
                        SwingUtilities.invokeLater(() -> {
                            AirConditioningMode modoAtual = arCondicionado.getModo();

                            boolean ventilaçaoNaoPermitida = ordem.getModo() == AirConditioningMode.Ventilação && modoAtual != AirConditioningMode.Desligado && modoAtual != AirConditioningMode.Ventilação;

                            if (ventilaçaoNaoPermitida) {
                                System.out.println("Ordem de ventilação ignorada | Modo atual: " + modoAtual);
                                return;
                            }

                            arCondicionado.setTemperatura(ordem.getTemperatura());
                            arCondicionado.setModo(ordem.getModo());

                            estado.setText("Modo: " + ordem.getModo() + " - " + ordem.getTemperatura() + "ºC");

                            String descriçao = "Ar condicionado em modo " + ordem.getModo() + " a " + ordem.getTemperatura() + "ºC";
                            String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                            historico.addElement(descriçao + " - " + timestamp);

                            System.out.println("Ordem recebida: " + ordem);
                        });
                    } else {
                        System.out.println("Evento ignorado pelo atuador de AC: " + evento);
                    }
                }
            } catch (IOException | ClassNotFoundException e) {
                SwingUtilities.invokeLater(() -> {
                    if (janela.isDisplayable()) {
                        JOptionPane.showMessageDialog(janela, "A ligação ao servidor foi terminada: " + e.getMessage(), "Ligação perdida", JOptionPane.ERROR_MESSAGE);
                        janela.dispose();
                        System.err.println("Ligação ao servidor terminada: " + e.getMessage());
                    }
                });
            }
        }, "leitor-ordens-ac");

        leitor.start();
    }
}
