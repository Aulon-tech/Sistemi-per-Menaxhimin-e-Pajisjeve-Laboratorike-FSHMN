package fshmn.lab.server.service;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;
import fshmn.lab.common.Text;
import fshmn.lab.model.DamageReport;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Loan;
import fshmn.lab.model.MaintenanceRecord;
import fshmn.lab.model.Reservation;
import fshmn.lab.model.User;
import fshmn.lab.server.concurrency.TypeLockManager;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.LoanDao;
import fshmn.lab.server.db.MaintenanceDao;
import fshmn.lab.server.db.ReservationDao;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Huazimi (marrja fizike) dhe kthimi i pajisjeve.
 *
 * <p>Përdor DY mekanizma sinkronizimi:</p>
 * <ul>
 *   <li><b>Semaphore</b> ({@link UnitSemaphores}) – numri i njësive fizikisht në raft. Një huazim duhet
 *       të marrë një leje; nëse s'ka leje, refuzohet menjëherë.</li>
 *   <li><b>Lock</b> ({@link TypeLockManager}) – ndryshimet e gjendjes (njësi/rezervim/huazim) për një lloj
 *       ndodhin atomikisht.</li>
 * </ul>
 * Rendi: së pari semafori (pa mbajtur lock), pastaj lock-u → nuk ka deadlock, sepse kthimi
 * (që liron semaforin) nuk pret kurrë për semaforin.
 */
public final class LoanService {
    /** Pajisja mund të merret deri në 15 min para fillimit të rezervimit. */
    public static final Duration EARLY_PICKUP = Duration.ofMinutes(15);
    private static final long PERMIT_TIMEOUT_MS = 500;

    private final Database db;
    private final CatalogDao catalog;
    private final ReservationDao reservations;
    private final LoanDao loans;
    private final MaintenanceDao maintenance;
    private final AuditDao audit;
    private final TypeLockManager locks;
    private final UnitSemaphores semaphores;
    private final ReservationService reservationService;
    private final Clock clock;

    public LoanService(Database db, CatalogDao catalog, ReservationDao reservations, LoanDao loans,
                       MaintenanceDao maintenance, AuditDao audit, TypeLockManager locks, UnitSemaphores semaphores,
                       ReservationService reservationService, Clock clock) {
        this.db = db;
        this.catalog = catalog;
        this.reservations = reservations;
        this.loans = loans;
        this.maintenance = maintenance;
        this.audit = audit;
        this.locks = locks;
        this.semaphores = semaphores;
        this.reservationService = reservationService;
        this.clock = clock;
    }

    /** Marrja e pajisjes për një rezervim ekzistues. */
    public Loan checkout(User actor, long reservationId) {
        Reservation r = reservationService.get(reservationId);
        if (r.userId() != actor.id() && !actor.isStaff()) {
            throw LabException.forbidden("Mund të merrni vetëm pajisjet e rezervuara nga ju");
        }
        if (r.status() != Reservation.Status.ACTIVE) {
            throw LabException.conflict("Rezervimi #" + reservationId + " nuk është aktiv (statusi: " + r.status() + ")");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (now.isBefore(r.start().minus(EARLY_PICKUP))) {
            throw LabException.conflict("Pajisja mund të merret më herët se " + EARLY_PICKUP.toMinutes()
                    + " minuta para fillimit (" + Text.fmt(r.start()) + ")");
        }
        if (!now.isBefore(r.end())) {
            throw LabException.conflict("Intervali i rezervimit ka përfunduar");
        }
        long typeId = r.typeId();

        // 1) SEMAFORI: a ka të paktën një njësi fizikisht në raft?
        if (!semaphores.tryAcquire(typeId, PERMIT_TIMEOUT_MS)) {
            throw new LabException(ErrorCode.NOT_AVAILABLE, "Asnjë njësi e '" + r.typeName()
                    + "' nuk është fizikisht në raft tani (të gjitha janë të huazuara ose në mirëmbajtje)");
        }
        boolean success = false;
        try {
            // 2) LOCK + TRANSAKSION: ndryshimi atomik i gjendjeve
            Loan loan = locks.withLock(typeId, () -> db.inTransaction(c -> {
                Reservation cur = reservations.findById(c, reservationId).orElseThrow();
                if (cur.status() != Reservation.Status.ACTIVE) {
                    throw LabException.conflict("Rezervimi nuk është më aktiv");
                }
                long unitId = cur.unitId();
                EquipmentUnit unit = catalog.findUnit(c, unitId).orElseThrow();
                if (unit.status() != EquipmentUnit.Status.AVAILABLE) {
                    // Njësia e caktuar ende s'është kthyer (vonesë) → provo një njësi tjetër në raft
                    Optional<Long> alt = reservations.findFreeUnit(c, typeId, now, cur.end(), cur.id(), true);
                    if (alt.isEmpty()) {
                        throw new LabException(ErrorCode.NOT_AVAILABLE, "Njësia " + unit.inventoryCode()
                                + " nuk është kthyer ende dhe nuk ka njësi zëvendësuese të lirë");
                    }
                    unitId = alt.get();
                    reservations.updateUnit(c, cur.id(), unitId);
                }
                if (!catalog.updateUnitStatus(c, unitId, EquipmentUnit.Status.AVAILABLE, EquipmentUnit.Status.ON_LOAN)) {
                    throw LabException.conflict("Njësia u ndryshua ndërkohë, provoni përsëri");
                }
                if (!reservations.updateStatus(c, cur.id(), Reservation.Status.ACTIVE, Reservation.Status.IN_USE)) {
                    throw LabException.conflict("Rezervimi u ndryshua ndërkohë");
                }
                long loanId = loans.insert(c, cur.id(), unitId, cur.userId(), actor.id(), now, cur.end());
                audit.log(c, actor.id(), "LOAN_CHECKOUT", "huazimi #" + loanId + " rezervimi #" + cur.id()
                        + " njësia #" + unitId, now);
                return loans.findById(c, loanId).orElseThrow();
            }));
            success = true;
            Log.info("Huazim #%d: %s mori %s (afati %s)", loan.id(), loan.username(), loan.inventoryCode(),
                    Text.fmt(loan.dueAt()));
            return loan;
        } finally {
            if (!success) {
                semaphores.release(typeId); // kthe lejen nëse huazimi dështoi
            }
        }
    }

    /** Huazim i menjëhershëm pa rezervim paraprak (krijon rezervim [tani, afati) dhe e merr). */
    public Loan walkIn(User actor, long typeId, LocalDateTime dueAt, String purpose) {
        LocalDateTime now = LocalDateTime.now(clock);
        Reservation r = reservationService.reserve(actor, typeId, now, dueAt, purpose == null ? "Huazim i menjëhershëm" : purpose);
        try {
            return checkout(actor, r.id());
        } catch (RuntimeException e) {
            reservationService.cancelSilently(r.id(), typeId);
            throw e;
        }
    }

    /**
     * Kthimi i pajisjes. Nëse kthehet e dëmtuar: krijohet raport dëmtimi + mirëmbajtje,
     * njësia kalon në MAINTENANCE dhe rezervimet e saj të ardhshme rishpërndahen.
     */
    public Map<String, Object> returnLoan(User actor, long loanId, EquipmentUnit.Condition condition, String notes) {
        Loan l = db.withConnection(c -> loans.findById(c, loanId))
                .orElseThrow(() -> LabException.notFound("Huazimi #" + loanId));
        if (l.userId() != actor.id() && !actor.isStaff()) {
            throw LabException.forbidden("Mund të ktheni vetëm pajisjet e huazuara nga ju");
        }
        if (!l.isOpen()) {
            throw LabException.conflict("Huazimi #" + loanId + " është kthyer tashmë");
        }
        EquipmentUnit.Condition cond = condition == null ? EquipmentUnit.Condition.GOOD : condition;
        String cleanNotes = Text.clean(notes, 500);
        long typeId = l.typeId();
        LocalDateTime now = LocalDateTime.now(clock);

        Map<String, Object> result = locks.withLock(typeId, () -> db.inTransaction(c -> {
            if (!loans.markReturned(c, loanId, now, cond, cleanNotes)) {
                throw LabException.conflict("Huazimi u kthye ndërkohë");
            }
            if (l.reservationId() != null) {
                reservations.updateStatus(c, l.reservationId(), Reservation.Status.IN_USE, Reservation.Status.COMPLETED);
            }
            boolean late = now.isAfter(l.dueAt());
            long lateMinutes = late ? Duration.between(l.dueAt(), now).toMinutes() : 0;
            Map<String, Object> out = JsonWritable.fields("loanId", loanId, "inventoryCode", l.inventoryCode(),
                    "returnedAt", now, "late", late, "lateMinutes", lateMinutes, "condition", cond);
            if (cond == EquipmentUnit.Condition.DAMAGED) {
                catalog.updateUnitStatusAndCondition(c, l.unitId(), EquipmentUnit.Status.ON_LOAN,
                        EquipmentUnit.Status.MAINTENANCE, EquipmentUnit.Condition.DAMAGED);
                String desc = cleanNotes != null ? cleanNotes : "Dëmtim i konstatuar gjatë kthimit";
                long dmgId = maintenance.insertDamage(c, l.unitId(), loanId, actor.id(), desc,
                        DamageReport.Severity.HIGH, now);
                long mId = maintenance.insertMaintenance(c, l.unitId(), dmgId, MaintenanceRecord.Kind.REPAIR,
                        "Riparim pas kthimit me dëmtim", null, now);
                maintenance.updateDamageStatus(c, dmgId, DamageReport.Status.IN_REPAIR);
                ReservationService.ReassignOutcome ro =
                        reservationService.reassignFutureReservations(c, actor.id(), typeId, l.unitId());
                out.put("unitStatus", EquipmentUnit.Status.MAINTENANCE);
                out.put("damageReportId", dmgId);
                out.put("maintenanceId", mId);
                out.put("reservationsReassigned", ro.reassigned());
                out.put("reservationsCancelled", ro.cancelled());
            } else {
                catalog.updateUnitStatusAndCondition(c, l.unitId(), EquipmentUnit.Status.ON_LOAN,
                        EquipmentUnit.Status.AVAILABLE, cond);
                out.put("unitStatus", EquipmentUnit.Status.AVAILABLE);
            }
            audit.log(c, actor.id(), "LOAN_RETURN", "huazimi #" + loanId + " gjendja " + cond
                    + (late ? " (vonesë " + lateMinutes + " min)" : ""), now);
            return out;
        }));
        if (result.get("unitStatus") == EquipmentUnit.Status.AVAILABLE) {
            semaphores.release(typeId); // njësia u kthye në raft → një leje më shumë
        }
        Log.info("Kthim i huazimit #%d (%s), gjendja %s", loanId, l.inventoryCode(), cond);
        return result;
    }

    public List<Loan> listForUser(long userId, boolean includeHistory) {
        return db.withConnection(c -> loans.listForUser(c, userId, includeHistory));
    }

    public List<Loan> listOpen() {
        return db.withConnection(loans::listOpen);
    }

    public List<Loan> listOverdue() {
        LocalDateTime now = LocalDateTime.now(clock);
        return db.withConnection(c -> loans.listOverdue(c, now));
    }

    /** Thirret nga punët e sfondit: huazimet me afat të kaluar → OVERDUE. */
    public int markOverdue() {
        LocalDateTime now = LocalDateTime.now(clock);
        int n = db.inTransaction(c -> loans.markOverdue(c, now));
        if (n > 0) {
            Log.warn("%d huazime u shënuan si të vonuara", n);
        }
        return n;
    }
}
