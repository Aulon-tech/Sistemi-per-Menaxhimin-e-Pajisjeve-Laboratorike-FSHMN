package fshmn.lab.client;

import fshmn.lab.common.Json;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.rmi.LabCallback;
import fshmn.lab.rmi.LabRemote;

import java.io.IOException;
import java.io.Serial;
import java.net.InetAddress;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Klient Java RMI: merr stub-in e {@link LabRemote} nga RMI Registry dhe thërret metodat e largëta.
 *
 * <p>Veprimet kryesore të rrjedhës (katalogu → disponueshmëria → rezervimi → huazimi → kthimi → dëmtimi)
 * thërrasin metodat e tipizuara të ndërfaqes ({@code reserve}, {@code checkout}, {@code returnLoan}…);
 * veprimet e tjera (raportet, administrimi) kalojnë nga {@link LabRemote#execute}.</p>
 *
 * <p>Për njoftimet live klienti eksporton vetë një objekt të largët ({@link LabCallback}) dhe ia jep serverit me
 * {@link LabRemote#subscribe}; serveri e thërret kur ndodh diçka (RMI callback).</p>
 */
public final class RmiLabClient implements LabApi {
    private final LabRemote remote;
    private final List<Consumer<Message>> listeners = new CopyOnWriteArrayList<>();
    private volatile String token;
    private volatile Message currentUser;
    private volatile EventReceiver receiver;

    public RmiLabClient(String host, int port) throws IOException {
        InetAddress addr = InetAddress.getByName(host);
        if (addr.isLoopbackAddress() && System.getProperty("java.rmi.server.hostname") == null) {
            // callback-u i klientit duhet të arrihet nga serveri në të njëjtin kompjuter
            System.setProperty("java.rmi.server.hostname", "127.0.0.1");
        }
        Registry registry = LocateRegistry.getRegistry(host, port);
        try {
            this.remote = (LabRemote) registry.lookup(LabRemote.BINDING);
        } catch (NotBoundException e) {
            throw new IOException("Shërbimi RMI '" + LabRemote.BINDING + "' nuk është i regjistruar", e);
        }
        remote.ping(); // verifikon që lidhja funksionon
    }

    /** Stub-i i largët (për testet dhe demonstrimin). */
    public LabRemote remote() {
        return remote;
    }

    public String token() {
        return token;
    }

    @Override
    public Object call(String action, Message d) throws IOException {
        Message data = d == null ? new Message() : d;
        String t = token;
        return switch (action) {
            case Protocol.PING -> remote.ping();
            case Protocol.TYPE_LIST -> remote.listEquipmentTypes(t, data.getString("search"));
            case Protocol.TYPE_GET -> remote.getEquipmentType(t, data.requireLong("typeId"));
            case Protocol.AVAILABILITY -> remote.checkAvailability(t, data.requireLong("typeId"),
                    data.requireDateTime("start"), data.requireDateTime("end"));
            case Protocol.RESERVE -> remote.reserve(t, data.requireLong("typeId"), data.requireDateTime("start"),
                    data.requireDateTime("end"), data.getString("purpose"));
            case Protocol.RESERVATION_CANCEL -> remote.cancelReservation(t, data.requireLong("reservationId"));
            case Protocol.RESERVATION_MINE -> remote.myReservations(t, data.getBoolean("history", false));
            case Protocol.LOAN_CHECKOUT -> remote.checkout(t, data.requireLong("reservationId"));
            case Protocol.LOAN_WALKIN -> data.has("dueAt") ? remote.execute(t, action, plain(data)) : remote.walkIn(t, data.requireLong("typeId"),
                    data.getInt("hours") == null ? 2 : data.getInt("hours"), data.getString("purpose"));
            case Protocol.LOAN_RETURN -> remote.returnLoan(t, data.requireLong("loanId"), data.getString("condition"),
                    data.getString("notes"));
            case Protocol.LOAN_MINE -> remote.myLoans(t, data.getBoolean("history", false));
            case Protocol.DAMAGE_REPORT -> remote.reportDamage(t, data.requireLong("unitId"),
                    data.getString("description"), data.getString("severity"));
            case Protocol.LOGIN -> {
                login(data.getString("username"), data.getString("password"));
                yield Map.of("token", token, "user", currentUser.asMap());
            }
            case Protocol.LOGOUT -> {
                logout();
                yield Map.of("loggedOut", true);
            }
            default -> remote.execute(t, action, plain(data));
        };
    }

    /** Kthen të dhënat në Map/List të thjeshta (të serializueshme) para dërgimit me RMI. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> plain(Message data) {
        return (Map<String, Object>) Json.parse(data.toJson());
    }

    @Override
    public Message login(String username, String password) throws IOException {
        Map<String, Object> r = remote.login(username, password);
        token = String.valueOf(r.get("token"));
        currentUser = r.get("user") instanceof Map<?, ?> m ? Message.fromMap(m) : new Message();
        return currentUser;
    }

    @Override
    public void logout() throws IOException {
        try {
            if (receiver != null) {
                remote.unsubscribe(receiver);
            }
            if (token != null) {
                remote.logout(token);
            }
        } finally {
            token = null;
            currentUser = null;
        }
    }

    @Override
    public Message currentUser() {
        return currentUser;
    }

    @Override
    public boolean isLoggedIn() {
        return token != null;
    }

    /** Eksporton objektin callback (vetëm një herë) dhe abonohet te serveri. */
    @Override
    public synchronized void addEventListener(Consumer<Message> listener) throws IOException {
        listeners.add(listener);
        if (receiver == null) {
            receiver = new EventReceiver(listeners);
            remote.subscribe(token, receiver);
        }
    }

    @Override
    public void close() {
        EventReceiver r = receiver;
        receiver = null;
        if (r != null) {
            try {
                UnicastRemoteObject.unexportObject(r, true);
            } catch (java.rmi.NoSuchObjectException ignored) {
                // tashmë i çeksportuar
            }
        }
    }

    /**
     * Objekti i largët i klientit që thirret nga serveri. Ekzekutohet në thread-et e RMI-së, ndaj dëgjuesit
     * duhet ta kalojnë punën grafike në EDT (SwingUtilities.invokeLater).
     */
    static final class EventReceiver extends UnicastRemoteObject implements LabCallback {
        @Serial
        private static final long serialVersionUID = 1L;
        private final transient List<Consumer<Message>> listeners;

        EventReceiver(List<Consumer<Message>> listeners) throws RemoteException {
            super(); // eksportohet në një portë të lirë
            this.listeners = listeners;
        }

        @Override
        public void onEvent(Map<String, Object> event) {
            Message m = Message.fromMap(event);
            for (Consumer<Message> l : listeners) {
                try {
                    l.accept(m);
                } catch (RuntimeException ignored) {
                    // një dëgjues me gabim nuk i prish të tjerët
                }
            }
        }
    }
}
