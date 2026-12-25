package fshmn.lab.server.service;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;
import fshmn.lab.common.Text;
import fshmn.lab.model.EquipmentType;
import fshmn.lab.model.Reservation;
import fshmn.lab.model.User;
import fshmn.lab.server.concurrency.TypeLockManager;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.ReservationDao;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rezervimi i pajisjeve për intervale kohore.
 *
 * <h2>Garancia kryesore</h2>
 * Për çdo lloj pajisjeje dhe çdo moment kohor, numri i rezervimeve aktive ≤ numri i njësive operative.
 * Për çdo njësi, nuk ekzistojnë dy rezervime aktive që mbivendosen.
 *
 * <h2>Si arrihet</h2>
 * Seksioni kritik "gjej njësi të lirë → fut rezervimin" ekzekutohet:
 * <ol>
 *   <li>nën lock-un e llojit ({@link TypeLockManager}) → serializim i kërkesave konkurruese për të njëjtin lloj;</li>
 *   <li>brenda një transaksioni DB → ose ruhet gjithçka, ose asgjë.</li>
 * </ol>
 * Testi kryesor: 2 njësi, 5 përdorues njëkohësisht për të njëjtin interval ⇒ saktësisht 2 pranohen.
 */
public final class ReservationService {
    public static final Duration MAX_ADVANCE = Duration.ofDays(90);
    public static final Duration PAST_TOLERANCE = Duration.ofMinutes(5);
    public static final Duration MIN_DURATION = Duration.ofMinutes(15);
    /** Nëse pajisja nuk merret brenda kësaj kohe pas fillimit, rezervimi skadon (no-show). */
    public static final Duration NO_SHOW_GRACE = Duration.ofMinutes(30);
    public static final int MAX_ACTIVE_PER_USER = 10;

    private final Database db;
    private final CatalogDao catalog;
    private final ReservationDao reservations;
    private final AuditDao audit;
    private final TypeLockManager locks;
    private final UnitSemaphores semaphores;
    private final Clock clock;

    public record ReassignOutcome(int reassigned, List<Long> cancelled) {
    }

    public ReservationService(Database db, CatalogDao catalog, ReservationDao reservations, AuditDao audit,
                              TypeLockManager locks, UnitSemaphores semaphores, Clock clock) {
        this.db = db;
        this.catalog = catalog;
        this.reservations = reservations;
        this.audit = audit;
        this.locks = locks;
        this.semaphores = semaphores;
        this.clock = clock;
    }

    public Reservation reserve(User actor, long typeId, LocalDateTime start, LocalDateTime end, String purpose) {
        final LocalDateTime s = start.truncatedTo(ChronoUnit.MINUTES);
        final LocalDateTime e = end.truncatedTo(ChronoUnit.MINUTES);
        EquipmentType type = db.withConnection(c -> catalog.findType(c, typeId))
                .orElseThrow(() -> LabException.notFound("Lloji i pajisjes #" + typeId));
        validateInterval(type, s, e);
        String cleanPurpose = Text.clean(purpose, 300);

        // ---------------- SEKSIONI KRITIK (lock për llojin + transaksion) ----------------
        return locks.withLock(typeId, () -> db.inTransaction(c -> {
            if (reservations.userHasOverlap(c, actor.id(), typeId, s, e)) {
                throw LabException.conflict("Keni tashmë një rezervim për '" + type.name()
                        + "' që mbivendoset me këtë interval");
            }
            if (reservations.countActiveForUser(c, actor.id()) >= MAX_ACTIVE_PER_USER) {
                throw LabException.conflict("Keni arritur limitin prej " + MAX_ACTIVE_PER_USER + " rezervimesh aktive");
            }
            Optional<Long> unitId = reservations.findFreeUnit(c, typeId, s, e, -1, false);
            if (unitId.isEmpty()) {
                throw new LabException(ErrorCode.NOT_AVAILABLE, String.format(
                        "Nuk ka njësi të lira të '%s' për intervalin %s – %s (të gjitha njësitë operative janë të rezervuara)",
                        type.name(), Text.fmt(s), Text.fmt(e)));
            }
            LocalDateTime now = LocalDateTime.now(clock);
            long id = reservations.insert(c, actor.id(), typeId, unitId.get(), s, e, cleanPurpose, now);
            audit.log(c, actor.id(), "RESERVE", "rezervimi #" + id + " lloji #" + typeId + " njësia #"
                    + unitId.get() + " [" + s + ", " + e + ")", now);
            return reservations.findById(c, id).orElseThrow();
        }));
    }

    public Reservation cancel(User actor, long reservationId) {
        Reservation r = get(reservationId);
        if (r.userId() != actor.id() && !actor.isStaff()) {
            throw LabException.forbidden("Mund të anuloni vetëm rezervimet tuaja");
        }
        return locks.withLock(r.typeId(), () -> db.inTransaction(c -> {
            if (!reservations.updateStatus(c, reservationId, Reservation.Status.ACTIVE, Reservation.Status.CANCELLED)) {
                throw LabException.conflict("Vetëm rezervimet aktive (pajisja ende e pamarrë) mund të anulohen");
            }
            audit.log(c, actor.id(), "RESERVATION_CANCEL", "rezervimi #" + reservationId, LocalDateTime.now(clock));
            return reservations.findById(c, reservationId).orElseThrow();
        }));
    }

    /** Anulim i brendshëm (p.sh. kur huazimi i menjëhershëm dështon pas krijimit të rezervimit). */
    void cancelSilently(long reservationId, long typeId) {
        locks.run(typeId, () -> db.inTransaction(c ->
                reservations.updateStatus(c, reservationId, Reservation.Status.ACTIVE, Reservation.Status.CANCELLED)));
    }

    public Reservation get(long reservationId) {
        return db.withConnection(c -> reservations.findById(c, reservationId))
                .orElseThrow(() -> LabException.notFound("Rezervimi #" + reservationId));
    }

    public List<Reservation> listForUser(long userId, boolean includeHistory) {
        return db.withConnection(c -> reservations.listForUser(c, userId, includeHistory));
    }

    /** Rezervimet e të gjithë përdoruesve; roli i stafit kontrollohet te RequestDispatcher. */
    public List<Reservation> listAll(boolean includeHistory) {
        return db.withConnection(c -> reservations.listAll(c, includeHistory));
    }

    /** Orari i zënies për një lloj; përdoruesit e thjeshtë nuk shohin emrat e të tjerëve (privatësi). */
    public List<Map<String, Object>> schedule(User viewer, long typeId, LocalDateTime from, LocalDateTime to) {
        if (!to.isAfter(from)) {
            throw LabException.badRequest("Intervali i orarit është i pavlefshëm");
        }
        List<Reservation> list = db.withConnection(c -> reservations.listForType(c, typeId, from, to));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Reservation r : list) {
            boolean visible = viewer.isStaff() || r.userId() == viewer.id();
            out.add(JsonWritable.fields("id", visible ? r.id() : null, "inventoryCode", r.inventoryCode(),
                    "start", r.start(), "end", r.end(), "status", r.status(),
                    "username", visible ? r.username() : "(i zënë)"));
        }
        return out;
    }

    public Map<String, Object> availability(long typeId, LocalDateTime start, LocalDateTime end) {
        if (!end.isAfter(start)) {
            throw LabException.badRequest("Fundi i intervalit duhet të jetë pas fillimit");
        }
        return db.withConnection(c -> {
            EquipmentType t = catalog.findType(c, typeId)
                    .orElseThrow(() -> LabException.notFound("Lloji i pajisjes #" + typeId));
            int free = reservations.countFreeUnits(c, typeId, start, end);
            return JsonWritable.fields("typeId", typeId, "type", t.name(), "lab", t.labName(), "start", start,
                    "end", end, "operationalUnits", t.operationalUnits(), "freeUnits", free,
                    "onShelfNow", semaphores.available(typeId), "available", free > 0);
        });
    }

    /** Thirret nga punët e sfondit: rezervimet e pamarra → EXPIRED. */
    public int expireNoShows() {
        LocalDateTime now = LocalDateTime.now(clock);
        int n = db.inTransaction(c -> reservations.expireNoShows(c, now.minus(NO_SHOW_GRACE)));
        if (n > 0) {
            Log.info("%d rezervime skaduan (pajisja nuk u mor brenda %d min)", n, NO_SHOW_GRACE.toMinutes());
        }
        return n;
    }

    /**
     * Kur një njësi del jashtë funksionit (mirëmbajtje/nxjerrje), rezervimet e saj të ardhshme
     * zhvendosen në njësi të tjera të lira; nëse s'ka, anulohen.
     * DUHET thirrur duke mbajtur lock-un e llojit dhe PASI statusi i njësisë është ndryshuar.
     */
    ReassignOutcome reassignFutureReservations(Connection c, Long actorId, long typeId, long unitId)
            throws SQLException {
        LocalDateTime now = LocalDateTime.now(clock);
        int reassigned = 0;
        List<Long> cancelled = new ArrayList<>();
        for (Reservation r : reservations.listActiveForUnit(c, unitId, now)) {
            Optional<Long> alt = reservations.findFreeUnit(c, typeId, r.start(), r.end(), r.id(), false);
            if (alt.isPresent()) {
                reservations.updateUnit(c, r.id(), alt.get());
                audit.log(c, actorId, "RESERVATION_REASSIGN", "rezervimi #" + r.id() + " njësia #" + unitId
                        + " → #" + alt.get(), now);
                reassigned++;
            } else {
                reservations.updateStatus(c, r.id(), Reservation.Status.ACTIVE, Reservation.Status.CANCELLED);
                audit.log(c, actorId, "RESERVATION_AUTO_CANCEL", "rezervimi #" + r.id()
                        + " (njësia #" + unitId + " jashtë funksionit, s'ka zëvendësim)", now);
                cancelled.add(r.id());
            }
        }
        return new ReassignOutcome(reassigned, cancelled);
    }

    private void validateInterval(EquipmentType type, LocalDateTime s, LocalDateTime e) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (!e.isAfter(s)) {
            throw LabException.badRequest("Fundi i intervalit duhet të jetë pas fillimit");
        }
        if (s.isBefore(now.minus(PAST_TOLERANCE))) {
            throw LabException.badRequest("Nuk mund të rezervoni për një kohë që ka kaluar");
        }
        if (s.isAfter(now.plus(MAX_ADVANCE))) {
            throw LabException.badRequest("Rezervimet lejohen deri në " + MAX_ADVANCE.toDays() + " ditë përpara");
        }
        Duration d = Duration.between(s, e);
        if (d.compareTo(MIN_DURATION) < 0) {
            throw LabException.badRequest("Kohëzgjatja minimale e rezervimit është " + MIN_DURATION.toMinutes() + " minuta");
        }
        if (d.toMinutes() > type.maxLoanHours() * 60L) {
            throw LabException.badRequest("Kohëzgjatja maksimale për '" + type.name() + "' është "
                    + type.maxLoanHours() + " orë");
        }
    }
}
