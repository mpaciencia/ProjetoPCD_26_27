package iscot.server;

import iscot.enums.Type;
import iscot.events.Event;
import iscot.enums.Areas;
import iscot.events.order.HighLevelOrderEvent;
import iscot.events.sensor.SensorEvent;
import iscot.events.RegistrationEvent;
import iscot.protocol.RegistrationResponse;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;

// servidor central: aceita ligações e cria uma thread por cliente
// cada thread regista o seu cliente, recebe os eventos dele e passa-os ao EventRouter
// o envio aos clientes nao é feito aqui, é feito pelas threads escritoras do EventRouter
public class IscoTServer {
    private static final int DEFAULT_PORT = 12345;
    // quem se liga e nao envia o registo em 10s é desligado
    private static final int REGISTRATION_TIMEOUT_MS = 10_000;

    private final EventRouter eventRouter = new EventRouter();

    // contadores partilhados pelas threads dos clientes, só usados em metodos synchronized
    private int nextDeviceNumber = 0;
    private long nextEventNumber = 0;

    public static void main(String[] args){
        int port;

        try {
            port = parsePort(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Erro: " + e.getMessage());
            System.err.println("Uso: java iscot.server.IscoTServer [PORT]");
            return;
        }

        new IscoTServer().start(port);
    }

    private static int parsePort(String[] args) {
        if(args.length > 1){
            throw new IllegalArgumentException("Indica zero ou um porto");
        }
        if(args.length == 0){
            return DEFAULT_PORT;
        }

        final int port;
        try {
            port = Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("O porto tem de ser um número");
        }

        if(port < 1 || port > 65535) {
            throw new IllegalArgumentException("O porto tem de estar entre 1 e 65535");
        }

        return port;
    }

    public void start(int port){
        try (ServerSocket serverSocket = new ServerSocket(port)){
            System.out.println("IscoT à escuta na porta " + port);

            while (true){
                Socket socket = serverSocket.accept();
                Thread clienThread = new Thread(
                        () -> handleClient(socket),
                        "iscot-client-" + socket.getRemoteSocketAddress()
                );
                // inicia uma nova thread que executa handleClient, assim a thread principal 
                // volta ao ciclo e chama outra vez accept -> o servidor pode aceitar outros clientes
                // enquanto a thread do primeiro cliente espera por dados
                clienThread.start();
            }
        } catch (IOException e) {
            System.err.println("Não foi possível iniciar o servidor: " + e.getMessage());
        }
    }

    // corre na thread dedicada ao cliente, desde o registo ate a ligação fechar
    public void handleClient(Socket socket){
        String deviceId = null;

        // o socket é fechado sozinho no fim do try
        try(socket) {
            socket.setSoTimeout(REGISTRATION_TIMEOUT_MS);
 
            ObjectOutputStream output = new ObjectOutputStream(socket.getOutputStream());
            output.flush();

            ObjectInputStream input = new ObjectInputStream(socket.getInputStream());
        
            Object firstObject = input.readObject();

            if (!(firstObject instanceof RegistrationEvent)){
                sendResponse(output, new RegistrationResponse(false, null, "O primeiro objeto enviado tem de ser um registo"));
                return;
            }
            // servidor obtem os dados do registo
            RegistrationEvent registration = (RegistrationEvent) firstObject;
            Type type = registration.getType();
            Areas clientArea = registration.getArea();

            if (type == null || registration.getArea() == null) {
                sendResponse(output, new  RegistrationResponse(false, null, "O registo tem tipo ou área inválida. "));
                return;
                }
            if (!isAcceptedType(type)) {
                sendResponse(output, new RegistrationResponse(false, null, "Tipo de cliente não aceite: " + type));
                return;
            }
            // atribuir o id e guardar o cliente
            deviceId = registerClient(registration);

            sendResponse(output, new RegistrationResponse(true, deviceId, "Registo aceite."));

            // só depois de enviar a resposta: a partir daqui quem escreve no output é a
            // escritora do router, assim nunca ha duas threads a escrever no mesmo stream
            eventRouter.register(
                    deviceId,
                    registration.getType(),
                    registration.getArea(),
                    socket,
                    output
            );

            System.out.println("Cliente registado: " + deviceId + " | área=" + registration.getArea());

            // O timeout aplica-se apenas à espera pelo registo.
            // desativar o timeout de leitura, a thread pode esperar
            // indefinidamente por novos objetos ou pelo fecho da ligacao
            socket.setSoTimeout(0);

            /* Recebe os eventos do cliente, valida-os, atribui-lhes um ID e
            * encaminha-os. O ciclo termina quando a ligação é fechada, porque
            * o readObject lança uma exceção.
            */
            while (true) {
                // readObject bloqueia enquanto o cliente nao envia nada, 
                // ciclo nao fica a consumir CPU infinita
                Object object = input.readObject();

                if (!(object instanceof Event)) {
                    String objectDescription = object == null ? "null" : object.getClass().getName();
                    System.err.println("Objeto inesperado de " + deviceId + ": " + objectDescription);
                    continue;
                }

                Event event = (Event) object;

                if(!isValidClientEvent(type, clientArea, event)){
                    System.err.println("Evento inválido de " + deviceId + ": " + event);
                    continue;
                }
                
                try {
                    long eventId = assignNextEventId(event);

                    System.out.println("Evento válido recebido de " + deviceId + " com eventId=" + eventId + ": " + event);
                    
                    eventRouter.route(event);
                } catch (IllegalStateException e){
                    System.err.println("Evento de " +  deviceId + " já tinha um eventId: " + event);
                }
           }
        } catch (EOFException | SocketException e) {
            // fecho normal ou perda da ligação.
        } catch (ClassNotFoundException e ) {
            System.err.println("Classe recebida desconhecida: " + e.getMessage());
        } catch (IOException e){
            System.err.println("Erro na ligação " + socket.getRemoteSocketAddress() + ": " + e.getMessage());
        } finally {
            // finally executa quer o tratamento termine normalmente, quer ocorra excecao
            if (deviceId != null) {
                eventRouter.unregister(deviceId);
                System.out.println("Cliente desligado: " + deviceId);
            }
        }
    }

    private boolean isAcceptedType(Type type) {
        return type == Type.SENSOR
                || type == Type.DECIDER
                || type == Type.ACTUATOR;
    }

    // um cliente só pode publicar eventos da sua area e do seu tipo (sensor -> leituras, decisor -> ordens)
    private boolean isValidClientEvent(Type clientType, Areas clientArea, Event event){
        if(!clientArea.equals(event.getArea())){
            return false;
        }
        if (clientType == Type.SENSOR) {
            return event instanceof SensorEvent
                    && event.getType() == Type.SENSOR;
        }

        if (clientType == Type.DECIDER) {
            return event instanceof HighLevelOrderEvent
                    && event.getType() == Type.DECIDER;
        }
        // atuadores só consomem ordens, nao publicam eventos nesta fase
        return false;
    }

    // synchronized para dois clientes ao mesmo tempo nao receberem o mesmo id
    private synchronized long assignNextEventId(Event event){
        long eventId = nextEventNumber;
        nextEventNumber++;

        event.assignEventId(eventId);
        return eventId;
    }

    // cria um id unico no sistema, ex: SENSOR-1, DECIDER-2
    private synchronized String registerClient(RegistrationEvent registration) {
        nextDeviceNumber++;
        return registration.getType() + "-" + nextDeviceNumber;
    }


    // escreve o objeto, envia os bytes pendentes e limpa a a cache interna do stream
    private void sendResponse(ObjectOutputStream output, RegistrationResponse response) throws IOException {
        output.writeObject(response);
        output.flush();
        output.reset();
    }
}


/* Resumo do percurso
Servidor abre a porta
        ↓
accept() espera por uma ligação
        ↓
cria uma thread dedicada ao cliente
        ↓
a thread recebe e valida RegistrationEvent
        ↓
atribui um ID ao cliente
        ↓
envia RegistrationResponse
        ↓
regista o cliente no EventRouter
        ↓
recebe, valida e encaminha eventos até a ligação fechar
        ↓
remove o cliente e fecha o socket
*/
