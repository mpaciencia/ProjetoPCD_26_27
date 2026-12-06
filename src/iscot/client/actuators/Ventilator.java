package iscot.client.actuators;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.desktop.SystemEventListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.UnknownHostException;
import javax.swing.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import iscot.client.ClientArgs;
import iscot.client.ServerConnection;
import iscot.client.gui.LightIcon;
import iscot.client.gui.VentilatorIcon;
import iscot.enums.Areas;
import iscot.enums.Type;
import iscot.events.order.AreaVentilationOrderEvent;
import iscot.events.Event;

public class Ventilator {
	// estado atual do ventilador; só é usado na thread
	private static boolean ligado = false;

	public static void main(String[] args) throws NumberFormatException, UnknownHostException, IOException,
			InterruptedException, ClassNotFoundException {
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
			System.out.println("Ventilador registado com ID: " + connection.getDeviceId());
		} catch (IOException e) {
			System.err.println("Error ao ligar ou registar o servidor: " + e.getMessage());
			System.exit(1);
			return;
		}

		JFrame janela = new JFrame("Ventilador em " + area);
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

		// Criar os componentes gráficos
		JPanel painel = new JPanel(new BorderLayout());

		VentilatorIcon ventilator = new VentilatorIcon();
		ventilator.setLigado(false);

		JLabel estado = new JLabel("Estado: desligado", SwingUtilities.CENTER);

		painel.add(ventilator, BorderLayout.CENTER);
		DefaultListModel<String> historico = new DefaultListModel<>();
		JList<String> listaHistorico = new JList<>(historico);
		JScrollPane historicoScroll = new JScrollPane(listaHistorico);
		historicoScroll.setBorder(BorderFactory.createTitledBorder("Histórico"));

		JPanel painelEstado = new JPanel(new BorderLayout());
		painelEstado.add(estado, BorderLayout.NORTH);
		painelEstado.add(historicoScroll, BorderLayout.CENTER);
		painel.add(painelEstado, BorderLayout.SOUTH);

		janela.setContentPane(painel);
		janela.setLocation(600, 400);
		janela.setMinimumSize(janela.getSize());
		janela.pack();
		janela.setVisible(true);

		Thread leitor = new Thread(() -> {
			try {
				while (true) {
					Event evento = connection.receiveEvent();

					if (evento instanceof AreaVentilationOrderEvent ordem) {
						SwingUtilities.invokeLater(() -> {
							System.out.println("Ordem recebida: " + ordem);

							// ordem repetida: este return só sai do invokeLater, a thread leitora continua
							if (ordem.isLigado() == ligado) {
								return;
							}
							ligado = ordem.isLigado();

							ventilator.setLigado(ordem.isLigado());

							String descricao = ordem.isLigado() ? "Ventilador ligado" : "Ventilador desligado";
							estado.setText("Estado: " + (ordem.isLigado() ? "ligado" : "desligado"));

							String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
							historico.addElement(descricao + " - " + timestamp);
						});
					} else {
						System.out.println("Evento ignorado pelo ventilador: " + evento);
					}
				}
			} catch (IOException | ClassNotFoundException e) {
				SwingUtilities.invokeLater(() -> {
					if (janela.isDisplayable()) {
						JOptionPane.showMessageDialog(janela, "a ligação ao servidor foi terminada: " + e.getMessage(),
								"Ligação perdida", JOptionPane.ERROR_MESSAGE);
						janela.dispose();
						System.err.println("Ligação ao servidor terminada: " + e.getMessage());
					}
				});
			}
		}, "leitor-ordens-ventilador");

		leitor.start();
	}
}
