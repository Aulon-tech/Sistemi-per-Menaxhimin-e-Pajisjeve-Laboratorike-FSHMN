package fshmn.lab;

import fshmn.lab.client.RmiLabClient;
import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.model.Role;
import fshmn.lab.rmi.LabRemote;
import fshmn.lab.server.LabServer;
import fshmn.lab.server.ServerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.RemoteException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Teste end-to-end për Java RMI: regjistri real, stub-e reale, thirrje paralele dhe callback. */
@DisplayName("Java RMI: shërbimi i largët dhe njoftimet live")
class RmiIntegrationTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 2, 10, 0);
    private static final LocalDateTime END = START.plusHours(2);

    private TestEnv env;
    private LabServer server;
    private int rmiPort;
    private long typeId;

    @BeforeEach
    void setUp() throws Exception {
        env = new TestEnv();
        for (int i = 1; i <= 5; i++) {
            env.user("student" + i);
        }
        typeId = env.type("Mikroskop optik", 2);
        startServer(32, 10_000);
    }

    /** Nis serverin në një portë të rastësishme; nëse është e zënë, provon një tjetër. */
    private void startServer(int maxCalls, long timeoutMs) throws RemoteException {
        for (int attempt = 1; ; attempt++) {
            rmiPort = ThreadLocalRandom.current().nextInt(20_000, 48_000);
            server = new LabServer(ServerConfig.forTests(rmiPort).withLimits(maxCalls, timeoutMs), env.s);
            try {
                server.start();
                return;
            } catch (RemoteException e) {
                if (attempt == 10) {
                    throw e;
                }
            }
        }
    }

    @AfterEach
    void tearDown() {
        server.close();
        env.close();
    }

    private RmiLabClient rmi(String user) throws Exception {
        RmiLabClient c = new RmiLabClient("localhost", rmiPort);
        if (user != null) {
            c.login(user, TestEnv.PASSWORD);
        }
        return c;
    }

    /** Nis të gjitha detyrat njëkohësisht (CountDownLatch) dhe kthen rezultatet. */
    private static List<String> race(List<Callable<String>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Callable<String> t : tasks) {
            futures.add(pool.submit(() -> {
                go.await();
                try {
                    return t.call();
                } catch (LabException e) {
                    return e.code().name();
                }
            }));
        }
        go.countDown();
        List<String> out = new ArrayList<>();
        for (Future<String> f : futures) {
            out.add(f.get(20, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return out;
    }

    @Test
    @DisplayName("TESTI KRYESOR me RMI: 5 klientë, 2 mikroskopë, i njëjti interval → 2 pranohen, 3 refuzohen")
    void fiveRmiClientsTwoAccepted() throws Exception {
        List<RmiLabClient> clients = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            clients.add(rmi("student" + i));
        }
        List<Callable<String>> tasks = new ArrayList<>();
        for (RmiLabClient c : clients) {
            tasks.add(() -> {
                Map<String, Object> r = c.remote().reserve(c.token(), typeId, START, END, "Testi kryesor");
                return "OK:" + r.get("inventoryCode");
            });
        }
        List<String> results = race(tasks);
        long ok = results.stream().filter(s -> s.startsWith("OK")).count();
        long refused = results.stream().filter(ErrorCode.NOT_AVAILABLE.name()::equals).count();
        assertEquals(2, ok, results.toString());
        assertEquals(3, refused, results.toString());
        // dy rezervimet e pranuara janë në njësi të ndryshme
        assertEquals(2, results.stream().filter(s -> s.startsWith("OK")).distinct().count());
        clients.forEach(RmiLabClient::close);
    }

    @Test
    @DisplayName("40 klientë të njëkohshëm: çdo thirrje përgjigjet dhe asnjëherë nuk kalohet kufiri i thirrjeve")
    void manyConcurrentClients() throws Exception {
        List<Callable<String>> tasks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tasks.add(() -> {
                RmiLabClient c = rmi("student" + (1 + ThreadLocalRandom.current().nextInt(5)));
                for (int k = 0; k < 5; k++) {
                    c.callList(Protocol.TYPE_LIST, null);
                }
                return "OK";
            });
        }
        List<String> results = race(tasks);
        assertEquals(40, results.stream().filter("OK"::equals).count(), results.toString());
        Map<?, ?> stats = (Map<?, ?>) server.stats().get("rmi");
        int peak = ((Number) stats.get("peakCalls")).intValue();
        assertTrue(peak >= 1 && peak <= 32, "peak = " + peak);
        assertEquals(0, ((Number) stats.get("activeCalls")).intValue());
    }

    @Test
    @DisplayName("Mbingarkesë: kur të gjitha vendet janë të zëna, thirrja tjetër merr BUSY dhe serveri rimëkëmbet")
    void overloadIsRejectedWithBusy() throws Exception {
        server.close();
        startServer(1, 200);
        RmiLabClient slow = rmi("student1");
        RmiLabClient other = rmi("student2");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Map<String, Object>> reserving = env.s.locks().withLock(typeId, () -> {
            // testi mban lock-un e llojit → thirrja reserve() pret brenda serverit dhe zë vendin e vetëm
            Future<Map<String, Object>> call = pool.submit(
                    () -> slow.remote().reserve(slow.token(), typeId, START, END, null));
            long deadline = System.currentTimeMillis() + 3_000;
            while (activeCalls() == 0 && System.currentTimeMillis() < deadline) {
                Thread.onSpinWait();
            }
            assertEquals(ErrorCode.BUSY, assertThrows(LabException.class, () -> other.call(Protocol.PING, null)).code());
            return call;
        });
        assertEquals("ACTIVE", reserving.get(10, TimeUnit.SECONDS).get("status"));
        assertNotNull(other.call(Protocol.PING, null)); // vendi u lirua
        pool.shutdown();
    }

    private int activeCalls() {
        return ((Number) ((Map<?, ?>) server.stats().get("rmi")).get("activeCalls")).intValue();
    }

    @Test
    @DisplayName("Rezervimet e të gjithëve: stafi i sheh me emra, studenti merr FORBIDDEN")
    void staffSeesAllReservations() throws Exception {
        env.user("teknik", Role.TECHNICIAN);
        for (int i = 1; i <= 2; i++) {
            RmiLabClient c = rmi("student" + i);
            c.remote().reserve(c.token(), typeId, START, END, null);
        }
        List<Message> all = rmi("teknik").callList(Protocol.RESERVATION_ALL, null);
        assertEquals(List.of("student1", "student2"), all.stream().map(m -> m.getString("username")).sorted().toList());
        RmiLabClient student = rmi("student1");
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(LabException.class,
                () -> student.callList(Protocol.RESERVATION_ALL, null)).code());
    }

    @Test
    @DisplayName("Kërkesa të pavlefshme: veprim i panjohur → BAD_REQUEST; klasë e palejuar refuzohet nga filtri")
    void invalidRequests() throws Exception {
        RmiLabClient c = rmi("student1");
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class,
                () -> c.call("NUK_EKZISTON", null)).code());
        Map<String, Object> hostile = Map.of("search", new java.awt.Point(1, 2)); // jashtë listës së lejuar
        assertThrows(RemoteException.class, () -> c.remote().execute(c.token(), Protocol.TYPE_LIST, hostile));
        assertEquals(1, c.callList(Protocol.TYPE_LIST, null).size()); // shërbimi vazhdon normalisht
    }

    @Test
    @DisplayName("Rrjedha me metodat e tipizuara: katalog → disponueshmëri → rezervim → anulim; huazim → kthim")
    void typedWorkflow() throws Exception {
        RmiLabClient c = rmi("student1");
        LabRemote r = c.remote();
        String t = c.token();
        assertEquals(1, r.listEquipmentTypes(t, "mikroskop").size());
        assertEquals(2L, r.checkAvailability(t, typeId, START, END).get("freeUnits"));

        Map<String, Object> res = r.reserve(t, typeId, START, END, "Ushtrime");
        assertEquals("ACTIVE", res.get("status"));
        assertEquals(1L, r.checkAvailability(t, typeId, START, END).get("freeUnits"));
        assertEquals(1, r.myReservations(t, false).size());
        assertEquals("CANCELLED", r.cancelReservation(t, ((Number) res.get("id")).longValue()).get("status"));

        Map<String, Object> loan = r.walkIn(t, typeId, 2, "Matje");
        assertNotNull(loan.get("inventoryCode"));
        Map<String, Object> ret = r.returnLoan(t, ((Number) loan.get("id")).longValue(), "GOOD", null);
        assertEquals("AVAILABLE", ret.get("unitStatus"));
        c.close();
    }

    @Test
    @DisplayName("Siguria me RMI: fjalëkalim i gabuar, token i pavlefshëm dhe rol i pamjaftueshëm refuzohen")
    void securityAppliesToRmi() throws Exception {
        RmiLabClient anon = rmi(null);
        LabException bad = assertThrows(LabException.class, () -> anon.login("student1", "gabim123"));
        assertEquals(ErrorCode.UNAUTHORIZED, bad.code());
        LabException noToken = assertThrows(LabException.class,
                () -> anon.remote().listEquipmentTypes("token-i-rremë", null));
        assertEquals(ErrorCode.UNAUTHORIZED, noToken.code());

        RmiLabClient student = rmi("student1");
        LabException forbidden = assertThrows(LabException.class,
                () -> student.remote().execute(student.token(), Protocol.USER_LIST, null));
        assertEquals(ErrorCode.FORBIDDEN, forbidden.code());
    }

    @Test
    @DisplayName("Callback RMI: kur student2 rezervon, tekniku e sheh emrin, student1 merr njoftim pa emër")
    void callbackDeliversLiveEvents() throws Exception {
        env.user("teknik", Role.TECHNICIAN);
        RmiLabClient watcher = rmi("student1");
        BlockingQueue<Message> studentEvents = new LinkedBlockingQueue<>();
        watcher.addEventListener(studentEvents::add);
        RmiLabClient staff = rmi("teknik");
        BlockingQueue<Message> staffEvents = new LinkedBlockingQueue<>();
        staff.addEventListener(staffEvents::add);

        RmiLabClient actor = rmi("student2");
        actor.remote().reserve(actor.token(), typeId, START, END, null);

        Message full = staffEvents.poll(10, TimeUnit.SECONDS);
        assertNotNull(full, "Njoftimi live nuk erdhi");
        assertEquals(Protocol.RESERVE, full.getString("action"));
        assertEquals("student2", full.getString("actor"));
        assertTrue(full.getString("text").contains("Mikroskop optik"), full.getString("text"));
        assertEquals(typeId, full.getLong("typeId"));

        Message anonymous = studentEvents.poll(10, TimeUnit.SECONDS);
        assertNotNull(anonymous, "Njoftimi live nuk erdhi");
        assertNull(anonymous.getString("actor"));
        assertFalse(anonymous.getString("text").contains("student2"), anonymous.getString("text"));
        watcher.close();
        staff.close();
        actor.close();
    }
}
