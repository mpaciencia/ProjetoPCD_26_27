package iscot.client;

import iscot.events.Event;
import iscot.events.RegistrationEvent;
import iscot.protocol.RegistrationResponse;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

// ligação do cliente ao servidor, usada por sensores, decisores e atuadores
// trata do socket, dos canais de objetos e do registo inicial
public class ServerConnection {

    private final Socket socket;
    private ObjectInputStream input;
    private ObjectOutputStream output;
    private final String deviceId;

    // liga e regista o cliente; se correr mal lança IOException e o cliente nao arranca
    public ServerConnection(ClientArgs config) throws IOException {
        socket = new Socket(config.getHost(), config.getPort());

        // output com flush antes do input, tal como no servidor: o ObjectInputStream fica à espera
        // do cabeçalho do outro lado, se os dois criassem primeiro o input bloqueavam ambos
        output = new ObjectOutputStream(socket.getOutputStream());
        output.flush();

        input = new ObjectInputStream(socket.getInputStream());

        // o primeiro objeto enviado tem de ser o registo (area + tipo)
        RegistrationEvent registration = config.toRegistration();
        output.writeObject(registration);
        output.flush();

        try {
            // bloqueia ate o servidor aceitar ou recusar o registo
            Object response = input.readObject();

            if(!(response instanceof RegistrationResponse)) {
                throw new IOException("O servidor enviou uma resposta de registo inválido");
            }

            RegistrationResponse registrationResponse =  (RegistrationResponse) response;

            if(!registrationResponse.isAceite()) {
                throw new IOException("Registo recusado pelo servidor: " + registrationResponse.getMensagem());
            }

            deviceId = registrationResponse.getDeviceId();

            if(deviceId == null || deviceId.isBlank()) {
                throw new IOException("O servidor aceitou o registo sem avisar um deviceId");
            }

        } catch (ClassNotFoundException e) {
            close();
            throw new IOException("Não foi possível interpretar a resposta do servidor", e);
        } catch (IOException e) {
            close();
            throw e;
        }

    }

    public String getDeviceId() {
        return deviceId;
    }

    // nao é synchronized pq em cada cliente só uma thread envia eventos
    // (a do Swing nos sensores, a main nos decisores)
    public void sendEvent(Event event) throws IOException {
        output.writeObject(event);
        output.flush();
        // limpa a cache do stream, p nao guardar os eventos ja enviados
        output.reset();
    }

    // bloqueia ate chegar um evento; lança IOException se a ligação fechar
    public Event receiveEvent() throws IOException, ClassNotFoundException {
        Object message = input.readObject();

        if (!(message instanceof Event)) {
            throw new IOException("O servidor enviou um objeto que não é um evento");
        }
        return (Event) message;
    }

    // os finally garantem que o socket é sempre fechado, mesmo se um dos streams der erro
    public void close() throws IOException {
        try {
            input.close();
        } finally {
            try {
                output.close();
            } finally {
                socket.close();
            }
        }
    }

}
