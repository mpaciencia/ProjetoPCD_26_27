package iscot.client.actuators;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.client.gui.IrrigationIcon;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.order.AreaIrrigationOrderEvent;
import iscot.events.Event;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class IrrigationActuator {
    // estado atual da rega; só é usado na thread do Swing
    private static boolean ativa = false;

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
            System.out.println("Irrigation registado com ID: " + connection.getDeviceId());
        } catch (IOException e) {
            System.err.println("Error ao ligar ou registar o servidor: " + e.getMessage());
            System.exit(1);
            return;
        }

        JFrame janela = new JFrame("Rega em " + area);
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

        IrrigationIcon rega = new IrrigationIcon();
        rega.setAtiva(false);
        JLabel estado = new JLabel("Estado: rega desligada", SwingConstants.CENTER);

        DefaultListModel<String> historico = new DefaultListModel<>();
        JList<String> listaHistorico = new JList<>(historico);
        JScrollPane historicoScroll = new JScrollPane(listaHistorico);
        historicoScroll.setBorder(BorderFactory.createTitledBorder("Histórico"));

        JPanel painel = new JPanel(new BorderLayout());
        painel.add(rega, BorderLayout.CENTER);

        JPanel painelEstado = new JPanel(new BorderLayout());
        painelEstado.add(estado, BorderLayout.NORTH);
        painelEstado.add(historicoScroll, BorderLayout.CENTER);
        painel.add(painelEstado, BorderLayout.SOUTH);

        janela.setContentPane(painel);
        janela.pack();
        janela.setLocationRelativeTo(null);

        janela.setVisible(true);

        // desliga a rega quando passa a duração pedida na ordem.
        // o Timer do Swing executa este código na thread do Swing, tal como o invokeLater
        Timer fimDaRega = new Timer(0, e -> {
            ativa = false;
            rega.setAtiva(false);

            String descricao = "Rega terminada na zona " + rega.getZona();
            estado.setText("Estado: " + descricao);
            historico.addElement(descricao + " - "
                    + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        });
        fimDaRega.setRepeats(false);

        Thread leitor = new Thread(() -> {
            try {
                while (true) {
                    Event evento = connection.receiveEvent();

                    if (evento instanceof AreaIrrigationOrderEvent ordem) {
                        SwingUtilities.invokeLater(() -> {
                            System.out.println("Ordem recebida: " + ordem);

                            // se a ordem é para desligar, a zona e a duração não interessam
                            boolean mesmosDados = !ordem.isActive()
                                    || (ordem.getZona() == rega.getZona() && ordem.getDuracao() == rega.getDuracao());

                            // ordem repetida: este return só sai do invokeLater, a thread leitora continua
                            if (ordem.isActive() == ativa && mesmosDados) {
                                return;
                            }
                            ativa = ordem.isActive();

                            rega.setZona(ordem.getZona());
                            rega.setDuracao(ordem.getDuracao());
                            rega.setAtiva(ordem.isActive());

                            // cancela a contagem anterior e, se for para regar, começa uma nova
                            fimDaRega.stop();
                            if (ordem.isActive()) {
                                fimDaRega.setInitialDelay(ordem.getDuracao() * 60_000); // minutos -> ms
                                fimDaRega.start();
                            }

                            String descricao;
                            if (ordem.isActive()) {
                                descricao = "Rega ativa na zona " + ordem.getZona() + " durante " + ordem.getDuracao()
                                        + " min";
                            } else {
                                descricao = "Rega desligada na zona " + ordem.getZona();
                            }
                            estado.setText("Estado: " + descricao);
                            historico.addElement(descricao + " - "
                                    + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
                        });
                    } else {
                        System.out.println("Evento ignorado pelo atuador de rega: " + evento);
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
        }, "leitor-ordens-rega");

        leitor.start();
    }
}
