package fshmn.lab;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.model.Reservation;
import fshmn.lab.model.User;
import fshmn.lab.server.db.Jdbc;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Rezervimet dhe sinkronizimi i intervaleve")
class ReservationConcurrencyTest {
    private TestEnv env;

    @BeforeEach
    void setUp() {
        env = new TestEnv();
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    /**
     * TESTI KRYESOR I DETYRËS:
     * "Për dy pajisje të një lloji aplikojnë pesë përdorues për të njëjtin interval; pranohen maksimumi dy."
     * Përsëritet 25 herë për të rritur gjasat e kapjes së një race condition.
     */
    @RepeatedTest(value = 25, name = "përsëritja {currentRepetition}/{totalRepetitions}")
    @DisplayName("TESTI KRYESOR: 2 pajisje, 5 përdorues, i njëjti interval → saktësisht 2 pranohen")
    void fiveUsersTwoUnitsSameInterval() throws Exception {
        long typeId = env.type("Mikroskop", 2);
        List<User> users = IntStream.rangeClosed(1, 5).mapToObj(i -> env.user("student" + i)).toList();
        LocalDateTime start = TestEnv.at(2, 10);
        LocalDateTime end = TestEnv.at(2, 12);

        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (User u : users) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(); // të 5 thread-et nisen njëkohësisht
                try {
                    return env.s.reservations().reserve(u, typeId, start, end, "test");
                } catch (LabException e) {
                    return e;
                }
            }));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        go.countDown();

        List<Reservation> accepted = new ArrayList<>();
        List<LabException> rejected = new ArrayList<>();
        for (Future<Object> f : futures) {
            Object o = f.get(10, TimeUnit.SECONDS);
            if (o instanceof Reservation r) {
                accepted.add(r);
            } else {
                rejected.add((LabException) o);
            }
        }
        pool.shutdown();

        assertEquals(2, accepted.size(), "duhet të pranohen saktësisht 2 rezervime");
        assertEquals(3, rejected.size(), "duhet të refuzohen saktësisht 3");
        rejected.forEach(e -> assertEquals(ErrorCode.NOT_AVAILABLE, e.code()));
        assertNotEquals(accepted.get(0).unitId(), accepted.get(1).unitId(), "dy rezervimet në njësi të ndryshme");
        long inDb = env.db.withConnection(c ->
                Jdbc.count(c, "SELECT COUNT(*) FROM reservations WHERE status = 'ACTIVE'"));
        assertEquals(2, inDb, "databaza duhet të ketë vetëm 2 rezervime aktive");
    }

    @Test
    @DisplayName("Mbivendosja e pjesshme refuzohet; intervalet ngjitur pranohen")
    void partialOverlapAndAdjacentIntervals() {
        long typeId = env.type("Oshiloskop", 2);
        User a = env.user("ana");
        User b = env.user("besa");
        User c = env.user("cen");
        User d = env.user("dua");
        env.s.reservations().reserve(a, typeId, TestEnv.at(2, 10), TestEnv.at(2, 12), null);
        env.s.reservations().reserve(b, typeId, TestEnv.at(2, 10), TestEnv.at(2, 12), null);

        LabException ex = assertThrows(LabException.class,
                () -> env.s.reservations().reserve(c, typeId, TestEnv.at(2, 11), TestEnv.at(2, 13), null));
        assertEquals(ErrorCode.NOT_AVAILABLE, ex.code());

        // [12:00, 14:00) është ngjitur me [10:00, 12:00) → nuk ka konflikt
        env.s.reservations().reserve(c, typeId, TestEnv.at(2, 12), TestEnv.at(2, 14), null);
        // [08:00, 10:00) gjithashtu ngjitur
        env.s.reservations().reserve(d, typeId, TestEnv.at(2, 8), TestEnv.at(2, 10), null);
    }

    @Test
    @DisplayName("Anulimi liron kapacitetin")
    void cancelFreesCapacity() {
        long typeId = env.type("Spektrofotometer", 1);
        User a = env.user("ana");
        User b = env.user("besa");
        Reservation r = env.s.reservations().reserve(a, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null);
        assertThrows(LabException.class,
                () -> env.s.reservations().reserve(b, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null));
        env.s.reservations().cancel(a, r.id());
        Reservation rb = env.s.reservations().reserve(b, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null);
        assertEquals(r.unitId(), rb.unitId());
    }

    @Test
    @DisplayName("Përdoruesi nuk mund të anulojë rezervimin e tjetrit")
    void cannotCancelOthersReservation() {
        long typeId = env.type("Centrifuge", 1);
        User a = env.user("ana");
        User b = env.user("besa");
        Reservation r = env.s.reservations().reserve(a, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null);
        LabException ex = assertThrows(LabException.class, () -> env.s.reservations().cancel(b, r.id()));
        assertEquals(ErrorCode.FORBIDDEN, ex.code());
    }

    @Test
    @DisplayName("I njëjti përdorues nuk mund të rezervojë dy herë të njëjtin lloj në intervale që mbivendosen")
    void sameUserNoDoubleBooking() {
        long typeId = env.type("Multimeter", 5);
        User a = env.user("ana");
        env.s.reservations().reserve(a, typeId, TestEnv.at(4, 9), TestEnv.at(4, 11), null);
        LabException ex = assertThrows(LabException.class,
                () -> env.s.reservations().reserve(a, typeId, TestEnv.at(4, 10), TestEnv.at(4, 12), null));
        assertEquals(ErrorCode.CONFLICT, ex.code());
    }

    @Test
    @DisplayName("Validimi i intervalit: e kaluara, fund para fillimit, kohëzgjatje e tepërt")
    void intervalValidation() {
        long typeId = env.type("Mikroskop", 1);
        User a = env.user("ana");
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.reservations().reserve(a, typeId, TestEnv.at(1, 6), TestEnv.at(1, 7), null)).code());
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.reservations().reserve(a, typeId, TestEnv.at(2, 12), TestEnv.at(2, 10), null)).code());
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.reservations().reserve(a, typeId, TestEnv.at(2, 0), TestEnv.at(6, 0), null)).code()); // > 72 orë
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(LabException.class, () ->
                env.s.reservations().reserve(a, 9999, TestEnv.at(2, 10), TestEnv.at(2, 12), null)).code());
    }

    /**
     * Test stresi: 30 thread-e × 10 rezervime të rastësishme mbi 3 njësi.
     * Invariant: asnjë njësi nuk ka dy rezervime aktive që mbivendosen.
     */
    @Test
    @DisplayName("Stres: 300 kërkesa paralele – asnjë njësi e rezervuar dy herë")
    void stressNoDoubleBooking() throws Exception {
        long typeId = env.type("RaspberryPi", 3);
        int threads = 30;
        List<User> users = IntStream.rangeClosed(1, threads).mapToObj(i -> env.user("user" + i)).toList();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (User u : users) {
            futures.add(pool.submit(() -> {
                Random rnd = new Random(u.id());
                go.await();
                for (int k = 0; k < 10; k++) {
                    LocalDateTime s = TestEnv.at(5, 8).plusMinutes(30L * rnd.nextInt(20));
                    LocalDateTime e = s.plusMinutes(30L * (1 + rnd.nextInt(6)));
                    try {
                        env.s.reservations().reserve(u, typeId, s, e, null);
                        accepted.incrementAndGet();
                    } catch (LabException ignored) {
                        // NOT_AVAILABLE ose CONFLICT – e pritshme
                    }
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        List<Reservation> all = env.db.withConnection(c -> env.s.reservationDao().listAllBlocking(c));
        assertEquals(accepted.get(), all.size());
        assertTrue(all.size() > 0);
        Map<Long, List<Reservation>> byUnit = new HashMap<>();
        all.forEach(r -> byUnit.computeIfAbsent(r.unitId(), k -> new ArrayList<>()).add(r));
        assertTrue(byUnit.size() <= 3);
        for (List<Reservation> list : byUnit.values()) {
            for (int i = 0; i < list.size(); i++) {
                for (int j = i + 1; j < list.size(); j++) {
                    Reservation x = list.get(i);
                    Reservation y = list.get(j);
                    assertFalse(x.overlaps(y.start(), y.end()),
                            "Rezervim i dyfishtë në njësinë " + x.unitId() + ": #" + x.id() + " dhe #" + y.id());
                }
            }
        }
    }

    @Test
    @DisplayName("Disponueshmëria raporton numrin e saktë të njësive të lira")
    void availabilityCountsFreeUnits() {
        long typeId = env.type("Arduino", 3);
        env.s.reservations().reserve(env.user("ana"), typeId, TestEnv.at(2, 10), TestEnv.at(2, 12), null);
        Map<String, Object> av = env.s.reservations().availability(typeId, TestEnv.at(2, 11), TestEnv.at(2, 13));
        assertEquals(2, ((Number) av.get("freeUnits")).intValue());
        assertEquals(3, ((Number) av.get("operationalUnits")).intValue());
    }
}
