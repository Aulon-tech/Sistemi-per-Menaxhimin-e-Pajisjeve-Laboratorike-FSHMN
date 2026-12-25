package fshmn.lab;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.model.DamageReport;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Loan;
import fshmn.lab.model.MaintenanceRecord;
import fshmn.lab.model.Reservation;
import fshmn.lab.model.Role;
import fshmn.lab.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Huazimi, kthimi, mirëmbajtja dhe raportet")
class LoanAndMaintenanceTest {
    private TestEnv env;
    private User tech;

    @BeforeEach
    void setUp() {
        env = new TestEnv(); // ora: 2026-12-01 08:00
        tech = env.user("teknik", Role.TECHNICIAN);
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    private EquipmentUnit.Status unitStatus(long unitId) {
        return env.db.withConnection(c -> env.s.catalogDao().findUnit(c, unitId)).orElseThrow().status();
    }

    @Test
    @DisplayName("Huazimi dhe kthimi përditësojnë njësinë, rezervimin dhe semaforin")
    void checkoutAndReturn() {
        long typeId = env.type("Mikroskop", 2);
        User u = env.user("student1");
        assertEquals(2, env.s.semaphores().available(typeId));

        Reservation r = env.s.reservations().reserve(u, typeId, TestEnv.at(1, 8), TestEnv.at(1, 10), null);
        Loan loan = env.s.loans().checkout(u, r.id());
        assertEquals(1, env.s.semaphores().available(typeId), "një leje u konsumua");
        assertEquals(EquipmentUnit.Status.ON_LOAN, unitStatus(loan.unitId()));
        assertEquals(Reservation.Status.IN_USE, env.s.reservations().get(r.id()).status());

        env.clock.advance(Duration.ofHours(1));
        Map<String, Object> res = env.s.loans().returnLoan(u, loan.id(), EquipmentUnit.Condition.GOOD, null);
        assertEquals(false, res.get("late"));
        assertEquals(2, env.s.semaphores().available(typeId), "leja u kthye");
        assertEquals(EquipmentUnit.Status.AVAILABLE, unitStatus(loan.unitId()));
        assertEquals(Reservation.Status.COMPLETED, env.s.reservations().get(r.id()).status());

        LabException again = assertThrows(LabException.class,
                () -> env.s.loans().returnLoan(u, loan.id(), EquipmentUnit.Condition.GOOD, null));
        assertEquals(ErrorCode.CONFLICT, again.code());
    }

    @Test
    @DisplayName("Pajisja nuk merret më herët se 15 min para fillimit")
    void checkoutTooEarly() {
        long typeId = env.type("Mikroskop", 1);
        User u = env.user("student1");
        Reservation r = env.s.reservations().reserve(u, typeId, TestEnv.at(1, 12), TestEnv.at(1, 14), null);
        assertEquals(ErrorCode.CONFLICT, assertThrows(LabException.class, () -> env.s.loans().checkout(u, r.id())).code());
        env.clock.set(TestEnv.at(1, 11).plusMinutes(50));
        env.s.loans().checkout(u, r.id());
    }

    @Test
    @DisplayName("Semafori: 5 huazime të menjëhershme paralele për 2 njësi → vetëm 2 kalojnë")
    void concurrentWalkInsLimitedBySemaphore() throws Exception {
        long typeId = env.type("Oshiloskop", 2);
        List<User> users = IntStream.rangeClosed(1, 5).mapToObj(i -> env.user("stud" + i)).toList();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (User u : users) {
            futures.add(pool.submit(() -> {
                go.await();
                try {
                    return env.s.loans().walkIn(u, typeId, TestEnv.at(1, 11), null);
                } catch (LabException e) {
                    return e;
                }
            }));
        }
        go.countDown();
        int ok = 0;
        for (Future<Object> f : futures) {
            Object o = f.get(10, TimeUnit.SECONDS);
            if (o instanceof Loan) {
                ok++;
            } else {
                assertEquals(ErrorCode.NOT_AVAILABLE, ((LabException) o).code());
            }
        }
        pool.shutdown();
        assertEquals(2, ok);
        assertEquals(0, env.s.semaphores().available(typeId));
        assertEquals(2, env.s.loans().listOpen().size());
    }

    @Test
    @DisplayName("Kthimi me dëmtim → mirëmbajtje; rezervimi i ardhshëm zhvendoset në njësinë tjetër")
    void damagedReturnReassignsFutureReservation() {
        long typeId = env.type("Centrifuge", 2);
        User a = env.user("ana");
        User b = env.user("besa");
        Loan loan = env.s.loans().walkIn(a, typeId, TestEnv.at(1, 10), null);
        Reservation future = env.s.reservations().reserve(b, typeId, TestEnv.at(2, 10), TestEnv.at(2, 12), null);
        assertEquals(loan.unitId(), future.unitId(), "njësia e parë caktohet fillimisht");

        Map<String, Object> res = env.s.loans().returnLoan(a, loan.id(), EquipmentUnit.Condition.DAMAGED, "Rotori dridhet");
        assertEquals(EquipmentUnit.Status.MAINTENANCE, res.get("unitStatus"));
        assertEquals(1, res.get("reservationsReassigned"));
        assertEquals(EquipmentUnit.Status.MAINTENANCE, unitStatus(loan.unitId()));
        Reservation moved = env.s.reservations().get(future.id());
        assertEquals(Reservation.Status.ACTIVE, moved.status());
        assertTrue(moved.unitId() != loan.unitId(), "rezervimi u zhvendos në njësi tjetër");
        assertEquals(1, env.s.semaphores().available(typeId), "njësia e dëmtuar nuk kthehet në raft");

        // Riparimi
        List<MaintenanceRecord> open = env.s.maintenance().listMaintenance(true);
        assertEquals(1, open.size());
        MaintenanceRecord done = env.s.maintenance().completeMaintenance(tech, open.get(0).id(),
                MaintenanceRecord.Outcome.REPAIRED, EquipmentUnit.Condition.GOOD, 25.5, "U zëvendësua kushineta");
        assertEquals(MaintenanceRecord.Status.DONE, done.status());
        assertEquals(EquipmentUnit.Status.AVAILABLE, unitStatus(loan.unitId()));
        assertEquals(2, env.s.semaphores().available(typeId));
        assertEquals(DamageReport.Status.RESOLVED, env.s.maintenance().listDamage(null).get(0).status());
    }

    @Test
    @DisplayName("Mirëmbajtje e njësisë së vetme → rezervimet e ardhshme anulohen")
    void maintenanceCancelsWhenNoReplacement() {
        long typeId = env.type("Spektrofotometer", 1);
        User a = env.user("ana");
        Reservation r = env.s.reservations().reserve(a, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null);
        Map<String, Object> m = env.s.maintenance().startMaintenance(tech, r.unitId(),
                MaintenanceRecord.Kind.CALIBRATION, "Kalibrim vjetor", null);
        assertEquals(List.of(r.id()), m.get("reservationsCancelled"));
        assertEquals(Reservation.Status.CANCELLED, env.s.reservations().get(r.id()).status());
        assertEquals(0, env.s.semaphores().available(typeId));
        assertEquals(ErrorCode.NOT_AVAILABLE, assertThrows(LabException.class, () ->
                env.s.reservations().reserve(a, typeId, TestEnv.at(3, 9), TestEnv.at(3, 11), null)).code());
    }

    @Test
    @DisplayName("Dëmtim HIGH për njësi në raft → dërgohet automatikisht në mirëmbajtje")
    void highSeverityDamageAutoMaintenance() {
        long typeId = env.type("Inkubator", 1);
        long unitId = env.s.catalog().listUnits(typeId).get(0).id();
        Map<String, Object> r = env.s.maintenance().reportDamage(env.user("ana"), unitId, "Termostati nuk punon",
                DamageReport.Severity.HIGH);
        assertEquals(true, r.get("autoMaintenance"));
        assertEquals(EquipmentUnit.Status.MAINTENANCE, unitStatus(unitId));
    }

    @Test
    @DisplayName("Huazimet e vonuara shënohen OVERDUE dhe kthimi raporton vonesën")
    void overdueLoans() {
        long typeId = env.type("Multimeter", 1);
        User a = env.user("ana");
        Loan loan = env.s.loans().walkIn(a, typeId, TestEnv.at(1, 9), null);
        env.clock.advance(Duration.ofHours(2)); // 10:00, afati ishte 09:00
        assertEquals(1, env.s.loans().markOverdue());
        assertEquals(1, env.s.reports().overdue().size());
        Map<String, Object> res = env.s.loans().returnLoan(a, loan.id(), EquipmentUnit.Condition.GOOD, null);
        assertEquals(true, res.get("late"));
        assertEquals(60L, res.get("lateMinutes"));
    }

    @Test
    @DisplayName("Rezervimet e pamarra skadojnë pas 30 minutave (no-show)")
    void noShowExpires() {
        long typeId = env.type("Mikroskop", 1);
        Reservation r = env.s.reservations().reserve(env.user("ana"), typeId, TestEnv.at(1, 9), TestEnv.at(1, 10), null);
        env.clock.set(TestEnv.at(1, 9).plusMinutes(20));
        assertEquals(0, env.s.reservations().expireNoShows());
        env.clock.set(TestEnv.at(1, 9).plusMinutes(31));
        assertEquals(1, env.s.reservations().expireNoShows());
        assertEquals(Reservation.Status.EXPIRED, env.s.reservations().get(r.id()).status());
    }

    @Test
    @DisplayName("Raporti i përdorimit llogarit orët dhe shfrytëzimin")
    void usageReport() {
        long typeId = env.type("Arduino", 2);
        User a = env.user("ana");
        Loan loan = env.s.loans().walkIn(a, typeId, TestEnv.at(1, 12), null);
        env.clock.advance(Duration.ofHours(3)); // 11:00
        env.s.loans().returnLoan(a, loan.id(), EquipmentUnit.Condition.GOOD, null);

        Map<String, Object> row = env.s.reports().usage(TestEnv.at(1, 0), TestEnv.at(2, 0)).stream()
                .filter(r -> r.get("typeId").equals(typeId)).findFirst().orElseThrow();
        assertEquals(1L, row.get("loans"));
        assertEquals(3.0, row.get("hoursUsed"));
        assertEquals(6.3, row.get("utilizationPct")); // 3 / (2 njësi × 24 orë) = 6.25% → 6.3
        assertFalse(env.s.reports().inventory().isEmpty());
        assertFalse(env.s.reports().topUsers(TestEnv.at(1, 0), TestEnv.at(2, 0), 5).isEmpty());
    }

    @Test
    @DisplayName("Përdoruesi nuk mund të kthejë huazimin e tjetrit")
    void cannotReturnOthersLoan() {
        long typeId = env.type("Mikroskop", 1);
        Loan loan = env.s.loans().walkIn(env.user("ana"), typeId, TestEnv.at(1, 10), null);
        User other = env.user("besa");
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(LabException.class,
                () -> env.s.loans().returnLoan(other, loan.id(), EquipmentUnit.Condition.GOOD, null)).code());
        env.s.loans().returnLoan(tech, loan.id(), EquipmentUnit.Condition.GOOD, null); // tekniku mundet
    }
}
