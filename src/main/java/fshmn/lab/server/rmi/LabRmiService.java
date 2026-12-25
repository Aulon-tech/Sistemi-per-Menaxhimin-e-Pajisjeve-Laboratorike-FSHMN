package fshmn.lab.server.rmi;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.model.User;
import fshmn.lab.rmi.LabCallback;
import fshmn.lab.rmi.LabRemote;
import fshmn.lab.server.RequestDispatcher;
import fshmn.lab.server.security.SessionManager;

import java.io.ObjectInputFilter;
import java.rmi.NoSuchObjectException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementimi në server i {@link LabRemote} (Java RMI).
 *
 * <p><b>Si funksionon:</b> objekti eksportohet me {@link UnicastRemoteObject} dhe regjistrohet në një
 * {@link Registry} me emrin {@link LabRemote#BINDING}. RMI runtime pranon lidhjet dhe e ekzekuton çdo thirrje
 * në një thread të veçantë – pra disa klientë thërrasin njëkohësisht. Për këtë arsye gjendja e përbashkët mbahet vetëm
 * në struktura thread-safe: {@link CopyOnWriteArrayList}, numërues atomikë dhe {@link Semaphore}.</p>
 *
 * <p><b>Mbrojtja nga mbingarkesa:</b> RMI krijon pa kufi thread-e, ndaj {@code callSlots} (Semaphore i drejtë) lejon
 * vetëm {@code maxCalls} thirrje njëkohësisht. Të tjerat presin deri në {@code callTimeoutMs}, pastaj marrin BUSY.</p>
 *
 * <p>Çdo metodë delegon te {@link RequestDispatcher#execute}, ku bëhen autentikimi dhe kontrolli i rolit; Lock-et
 * sipas llojit dhe Semaphore-t e njësive janë në shërbimet poshtë tij.</p>
 *
 * <p><b>Callback:</b> pas çdo ndryshimi (rezervim, kthim, dëmtim…) serveri njofton abonentët duke thirrur
 * {@link LabCallback#onEvent} në objektin e largët të klientit. Njoftimet dërgohen nga një pool i veçantë
 * thread-esh, që një klient i ngadaltë/i shkëputur të mos e vonojë kërkesën që shkaktoi ngjarjen.</p>
 */
public final class LabRmiService implements LabRemote {
    private record Subscriber(String token, LabCallback callback) {
    }

    private final RequestDispatcher dispatcher;
    private final SessionManager sessions;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ExecutorService notifier;
    private final AtomicLong calls = new AtomicLong();
    private final AtomicLong eventsSent = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger peak = new AtomicInteger();
    private final Semaphore callSlots;
    private Registry registry;
    private final int port;
    private final int maxCalls;
    private final long callTimeoutMs;

    /**
     * Lista e lejuar e klasave që pranohen nga rrjeti (mbrojtje nga deserializimi i objekteve të rrezikshme):
     * tipat standardë, datat, stub-et RMI (proxy, ndërfaqet e të cilëve kontrollohen gjithashtu) dhe klasat tona; gjithçka tjetër refuzohet.
     */
    private static final ObjectInputFilter ONLY_KNOWN_TYPES = ObjectInputFilter.Config.createFilter(
            "maxdepth=20;maxarray=10000;maxrefs=20000;java.lang.*;java.util.*;java.time.*;java.rmi.**;sun.rmi.**;"
                    + "java.lang.reflect.Proxy;jdk.proxy*;com.sun.proxy.*;fshmn.lab.**;!*");

    private LabRmiService(RequestDispatcher dispatcher, SessionManager sessions, int port, int maxCalls,
                          long callTimeoutMs) {
        this.maxCalls = maxCalls;
        this.callTimeoutMs = callTimeoutMs;
        this.callSlots = new Semaphore(maxCalls, true);
        this.dispatcher = dispatcher;
        this.sessions = sessions;
        this.port = port;
        AtomicInteger n = new AtomicInteger(1);
        this.notifier = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(1000), r -> {
            Thread t = new Thread(r, "rmi-callback-" + n.getAndIncrement());
            t.setDaemon(true);
            return t;
        }, new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    /** Krijon RMI Registry në portën e dhënë, eksporton shërbimin dhe e regjistron me emrin {@link #BINDING}. */
    public static LabRmiService start(RequestDispatcher dispatcher, SessionManager sessions, int port, int maxCalls,
                                      long callTimeoutMs) throws RemoteException {
        Registry registry = LocateRegistry.createRegistry(port); // dështon menjëherë nëse porta është e zënë
        LabRmiService service = new LabRmiService(dispatcher, sessions, port, maxCalls, callTimeoutMs);
        service.registry = registry;
        try {
            // objekti eksportohet në të njëjtën portë me regjistrin → vetëm një portë për firewall
            LabRemote stub = (LabRemote) UnicastRemoteObject.exportObject(service, port, ONLY_KNOWN_TYPES);
            registry.rebind(BINDING, stub);
        } catch (RemoteException e) {
            UnicastRemoteObject.unexportObject(registry, true);
            throw e;
        }
        dispatcher.setEventSink(service::publish);
        Log.info("Shërbimi RMI '%s' u regjistrua në portën %d", BINDING, port);
        return service;
    }

    /** Ndalim i rregullt: nuk pranon thirrje të reja dhe pret deri në 5 s që të mbarojnë ato në vazhdim. */
    public void stop() {
        dispatcher.setEventSink(null);
        notifier.shutdownNow();
        try {
            if (registry != null) {
                registry.unbind(BINDING);
                UnicastRemoteObject.unexportObject(registry, true);
            }
        } catch (Exception ignored) {
            // po ndalet gjithsesi
        }
        try {
            if (!callSlots.tryAcquire(maxCalls, 5, TimeUnit.SECONDS)) {
                Log.warn("Disa thirrje RMI nuk mbaruan në kohë");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            UnicastRemoteObject.unexportObject(this, true);
        } catch (NoSuchObjectException ignored) {
            // tashmë i çeksportuar
        }
    }

    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("port", port);
        m.put("calls", calls.get());
        m.put("activeCalls", active.get());
        m.put("peakCalls", peak.get());
        m.put("maxCalls", maxCalls);
        m.put("waitingCalls", callSlots.getQueueLength());
        m.put("rejectedCalls", rejected.get());
        m.put("subscribers", subscribers.size());
        m.put("eventsSent", eventsSent.get());
        return m;
    }

    // ------------------------------------------------------------------ thirrja e përbashkët

    /**
     * Ekzekuton veprimin nëpërmjet dispatcher-it dhe e kthen rezultatin në struktura të thjeshta të
     * serializueshme (Map/List/String/Number/Boolean). Gabimet kthehen si {@link LabException}.
     */
    private Object invoke(String token, String action, Message data) {
        calls.incrementAndGet();
        boolean slot = false;
        try {
            slot = callSlots.tryAcquire(callTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!slot) {
            rejected.incrementAndGet();
            throw new LabException(ErrorCode.BUSY, "Serveri ka shumë kërkesa në këtë moment. Provoni përsëri.");
        }
        peak.accumulateAndGet(active.incrementAndGet(), Math::max);
        try {
            return invokeInSlot(token, action, data);
        } finally {
            active.decrementAndGet();
            callSlots.release();
        }
    }

    private Object invokeInSlot(String token, String action, Message data) {
        String host;
        try {
            host = "rmi:" + RemoteServer.getClientHost();
        } catch (ServerNotActiveException e) {
            host = "rmi:local";
        }
        Message response = dispatcher.execute(null, action, token, data, host);
        // JSON → struktura të thjeshta: garanton që gjithçka që udhëton me RMI është e serializueshme
        Message plain = Message.parse(response.toJson());
        if (!plain.getBoolean("ok", false)) {
            Message err = plain.getMessage("error");
            ErrorCode code;
            try {
                code = ErrorCode.valueOf(err.getString("code"));
            } catch (RuntimeException e) {
                code = ErrorCode.INTERNAL;
            }
            throw new LabException(code, err.getString("message"));
        }
        return plain.get("data");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(String token, String action, Message data) {
        Object o = invoke(token, action, data);
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>(Map.of("value", String.valueOf(o)));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String token, String action, Message data) {
        Object o = invoke(token, action, data);
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object item : l) {
                if (item instanceof Map<?, ?> m) {
                    out.add((Map<String, Object>) m);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ sesioni

    @Override
    public Map<String, Object> login(String username, String password) {
        return object(null, Protocol.LOGIN, Message.of("username", username, "password", password));
    }

    @Override
    public void logout(String token) {
        subscribers.removeIf(s -> s.token().equals(token));
        invoke(token, Protocol.LOGOUT, null);
    }

    @Override
    public Map<String, Object> ping() {
        return object(null, Protocol.PING, null);
    }

    // ------------------------------------------------------------------ katalogu

    @Override
    public List<Map<String, Object>> listEquipmentTypes(String token, String search) {
        return list(token, Protocol.TYPE_LIST, Message.of("search", search == null ? "" : search));
    }

    @Override
    public Map<String, Object> getEquipmentType(String token, long typeId) {
        return object(token, Protocol.TYPE_GET, Message.of("typeId", typeId));
    }

    @Override
    public Map<String, Object> checkAvailability(String token, long typeId, LocalDateTime start, LocalDateTime end) {
        return object(token, Protocol.AVAILABILITY, Message.of("typeId", typeId,
                "start", Protocol.format(start), "end", Protocol.format(end)));
    }

    // ------------------------------------------------------------------ rezervimi

    @Override
    public Map<String, Object> reserve(String token, long typeId, LocalDateTime start, LocalDateTime end, String purpose) {
        return object(token, Protocol.RESERVE, Message.of("typeId", typeId, "start", Protocol.format(start),
                "end", Protocol.format(end), "purpose", purpose));
    }

    @Override
    public Map<String, Object> cancelReservation(String token, long reservationId) {
        return object(token, Protocol.RESERVATION_CANCEL, Message.of("reservationId", reservationId));
    }

    @Override
    public List<Map<String, Object>> myReservations(String token, boolean includeHistory) {
        return list(token, Protocol.RESERVATION_MINE, Message.of("history", includeHistory));
    }

    // ------------------------------------------------------------------ huazimi

    @Override
    public Map<String, Object> checkout(String token, long reservationId) {
        return object(token, Protocol.LOAN_CHECKOUT, Message.of("reservationId", reservationId));
    }

    @Override
    public Map<String, Object> walkIn(String token, long typeId, int hours, String purpose) {
        return object(token, Protocol.LOAN_WALKIN, Message.of("typeId", typeId, "hours", hours, "purpose", purpose));
    }

    @Override
    public Map<String, Object> returnLoan(String token, long loanId, String condition, String notes) {
        return object(token, Protocol.LOAN_RETURN, Message.of("loanId", loanId, "condition", condition, "notes", notes));
    }

    @Override
    public List<Map<String, Object>> myLoans(String token, boolean includeHistory) {
        return list(token, Protocol.LOAN_MINE, Message.of("history", includeHistory));
    }

    // ------------------------------------------------------------------ mirëmbajtja / e përgjithshme

    @Override
    public Map<String, Object> reportDamage(String token, long unitId, String description, String severity) {
        return object(token, Protocol.DAMAGE_REPORT, Message.of("unitId", unitId, "description", description,
                "severity", severity));
    }

    @Override
    public Object execute(String token, String action, Map<String, Object> data) {
        if (action == null || Protocol.LOGIN.equalsIgnoreCase(action)) {
            throw LabException.badRequest("Për identifikim përdorni metodën login()");
        }
        if (Protocol.LOGOUT.equalsIgnoreCase(action)) {
            logout(token);
            return Map.of("loggedOut", true);
        }
        return invoke(token, action, data == null ? null : Message.fromMap(data));
    }

    // ------------------------------------------------------------------ callback

    @Override
    public void subscribe(String token, LabCallback callback) {
        sessions.validate(token); // vetëm përdoruesit e identifikuar
        subscribers.removeIf(s -> s.callback().equals(callback));
        subscribers.add(new Subscriber(token, callback));
        Log.info("Klient RMI u abonua për njoftime live (gjithsej %d)", subscribers.size());
    }

    @Override
    public void unsubscribe(LabCallback callback) {
        subscribers.removeIf(s -> s.callback().equals(callback));
    }

    /** Thirret nga dispatcher-i pas çdo ndryshimi; i shpërndan njoftimet asinkronisht. */
    private void publish(String action, User actor, Object result) {
        if (subscribers.isEmpty()) {
            return;
        }
        Map<String, Object> full = EventText.describe(action, actor, result, true);
        Map<String, Object> anonymous = EventText.describe(action, actor, result, false);
        for (Subscriber s : subscribers) {
            notifier.execute(() -> deliver(s, actor, full, anonymous));
        }
    }

    /** Stafi dhe vetë autori shohin emrin; të tjerët marrin njoftim pa emër (privatësi, si te orari). */
    private void deliver(Subscriber s, User actor, Map<String, Object> full, Map<String, Object> anonymous) {
        User viewer = sessions.activeUser(s.token()).orElse(null);
        if (viewer == null) {
            subscribers.remove(s); // sesioni ka skaduar
            return;
        }
        boolean mayKnow = viewer.isStaff() || actor == null || viewer.id() == actor.id();
        try {
            s.callback().onEvent(mayKnow ? full : anonymous);
            eventsSent.incrementAndGet();
        } catch (RemoteException e) {
            subscribers.remove(s); // klienti u shkëput – hiqet nga lista
            Log.info("Abonenti RMI u hoq (i paarritshëm): %s", e.getClass().getSimpleName());
        }
    }
}
