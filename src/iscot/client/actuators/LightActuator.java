package iscot.client.actuators;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.client.gui.LightIcon;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.Event;
import iscot.events.order.AreaLightingOrderEvent;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class LightActuator {
    // estado atual da lâmpada; só é usado na thread do Swing
    private static boolean ligada = false;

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
            System.out.println("Luz registado com ID: " + connection.getDeviceId());
        } catch (IOException e) {
            System.err.println("Error ao ligar ou registar o servidor: " + e.getMessage());
            System.exit(1);
            return;
        }

        JFrame janela = new JFrame("Luz em " + area);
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

        LightIcon lampada = new LightIcon();
        lampada.setLigada(false);
        JLabel estado = new JLabel("Estado: desligada", SwingConstants.CENTER);

        DefaultListModel<String> historico = new DefaultListModel<>();
        JList<String> listaHistorico = new JList<>(historico);
        JScrollPane historicoScroll = new JScrollPane(listaHistorico);
        historicoScroll.setBorder(BorderFactory.createTitledBorder("Histórico"));

        JPanel painel = new JPanel(new BorderLayout());
        painel.add(lampada, BorderLayout.CENTER);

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

                    if (evento instanceof AreaLightingOrderEvent ordem) {
                        SwingUtilities.invokeLater(() -> {
                            System.out.println("Ordem recebida: " + ordem);

                            // se a ordem é para desligar, a intensidade não interessa
                            boolean mesmaIntensidade = !ordem.isLigada()
                                    || ordem.getIntensidade() == lampada.getIntensidade();

                            // ordem repetida: este return só sai do invokeLater, a thread leitora continua
                            if (ordem.isLigada() == ligada && mesmaIntensidade) {
                                return;
                            }
                            ligada = ordem.isLigada();

                            lampada.setIntensidade(ordem.getIntensidade());
                            lampada.setLigada(ordem.isLigada());

                            String descricao;
                            if (ordem.isLigada())
                                descricao = "Lâmpada ligada - intensidade " + ordem.getIntensidade() + "%";
                            else
                                descricao = "Lâmpada desligada";

                            estado.setText("Estado: " + descricao);
                            historico.addElement(descricao + " - "
                                    + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
                        });
                    } else {
                        System.out.println("Evento ignorado pelo atuador de luz: " + evento);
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
        }, "leitor-ordens-luz");

        leitor.start();
    }
}
