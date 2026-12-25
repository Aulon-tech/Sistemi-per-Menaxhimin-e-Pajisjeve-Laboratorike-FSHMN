package fshmn.lab.server.service;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Text;
import fshmn.lab.model.DamageReport;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.MaintenanceRecord;
import fshmn.lab.model.User;
import fshmn.lab.server.concurrency.TypeLockManager;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.LoanDao;
import fshmn.lab.server.db.MaintenanceDao;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Gjendja fizike, dëmtimet, riparimet/mirëmbajtja e njësive. */
public final class MaintenanceService {
    private final Database db;
    private final CatalogDao catalog;
    private final LoanDao loans;
    private final MaintenanceDao maintenance;
    private final AuditDao audit;
    private final TypeLockManager locks;
    private final UnitSemaphores semaphores;
    private final ReservationService reservationService;
    private final Clock clock;

    public MaintenanceService(Database db, CatalogDao catalog, LoanDao loans, MaintenanceDao maintenance,
                              AuditDao audit, TypeLockManager locks, UnitSemaphores semaphores,
                              ReservationService reservationService, Clock clock) {
        this.db = db;
        this.catalog = catalog;
        this.loans = loans;
        this.maintenance = maintenance;
        this.audit = audit;
        this.locks = locks;
        this.semaphores = semaphores;
        this.reservationService = reservationService;
        this.clock = clock;
    }

    /**
     * Çdo përdorues mund të raportojë dëmtim. Nëse dëmtimi është HIGH dhe njësia është në raft,
     * ajo dërgohet automatikisht në mirëmbajtje (që të mos huazohet më).
     */
    public Map<String, Object> reportDamage(User actor, long unitId, String description, DamageReport.Severity severity) {
        String desc = Text.clean(description, 1000);
        if (desc == null) {
            throw LabException.badRequest("Përshkrimi i dëmtimit është i detyrueshëm");
        }
        DamageReport.Severity sev = severity == null ? DamageReport.Severity.MEDIUM : severity;
        EquipmentUnit unit = getUnit(unitId);
        LocalDateTime now = LocalDateTime.now(clock);
        long dmgId = db.inTransaction(c -> {
            long id = maintenance.insertDamage(c, unitId, null, actor.id(), desc, sev, now);
            audit.log(c, actor.id(), "DAMAGE_REPORT", "dëmtimi #" + id + " njësia " + unit.inventoryCode()
                    + " (" + sev + ")", now);
            return id;
        });
        Map<String, Object> out = JsonWritable.fields("damageReportId", dmgId, "unit", unit.inventoryCode(),
                "severity", sev, "autoMaintenance", false);
        if (sev == DamageReport.Severity.HIGH && unit.status() == EquipmentUnit.Status.AVAILABLE) {
            try {
                Map<String, Object> m = startMaintenance(actor, unitId, MaintenanceRecord.Kind.REPAIR,
                        "Automatikisht pas raportit të dëmtimit #" + dmgId, dmgId);
                out.put("autoMaintenance", true);
                out.put("maintenance", m);
            } catch (LabException e) {
                out.put("autoMaintenanceError", e.getMessage());
            }
        }
        return out;
    }

    /** Dërgon një njësi nga rafti në mirëmbajtje. */
    public Map<String, Object> startMaintenance(User actor, long unitId, MaintenanceRecord.Kind kind,
                                                String description, Long damageReportId) {
        EquipmentUnit unit = getUnit(unitId);
        switch (unit.status()) {
            case ON_LOAN -> throw LabException.conflict("Njësia " + unit.inventoryCode()
                    + " është e huazuar; regjistrojeni mirëmbajtjen pasi të kthehet");
            case MAINTENANCE -> throw LabException.conflict("Njësia është tashmë në mirëmbajtje");
            case RETIRED -> throw LabException.conflict("Njësia është nxjerrë nga përdorimi");
            default -> {
            }
        }
        long typeId = unit.typeId();
        // Njësia largohet nga rafti → merr një leje nga semafori
        if (!semaphores.tryAcquire(typeId, 0)) {
            throw new LabException(ErrorCode.BUSY, "Njësitë e këtij lloji janë duke u huazuar në këtë moment, provoni përsëri");
        }
        try {
            LocalDateTime now = LocalDateTime.now(clock);
            return locks.withLock(typeId, () -> db.inTransaction(c -> {
                if (!catalog.updateUnitStatus(c, unitId, EquipmentUnit.Status.AVAILABLE, EquipmentUnit.Status.MAINTENANCE)) {
                    throw LabException.conflict("Statusi i njësisë u ndryshua ndërkohë");
                }
                long mId = maintenance.insertMaintenance(c, unitId, damageReportId,
                        kind == null ? MaintenanceRecord.Kind.INSPECTION : kind, Text.clean(description, 1000),
                        actor.isStaff() ? actor.id() : null, now);
                if (damageReportId != null) {
                    maintenance.updateDamageStatus(c, damageReportId, DamageReport.Status.IN_REPAIR);
                }
                ReservationService.ReassignOutcome ro =
                        reservationService.reassignFutureReservations(c, actor.id(), typeId, unitId);
                audit.log(c, actor.id(), "MAINT_START", "mirëmbajtja #" + mId + " njësia " + unit.inventoryCode(), now);
                return JsonWritable.fields("maintenance", maintenance.findMaintenance(c, mId).orElseThrow(),
                        "reservationsReassigned", ro.reassigned(), "reservationsCancelled", ro.cancelled());
            }));
        } catch (RuntimeException e) {
            semaphores.release(typeId);
            throw e;
        }
    }

    /** Përfundon mirëmbajtjen: njësia kthehet në raft (REPAIRED) ose nxirret nga përdorimi (UNREPAIRABLE). */
    public MaintenanceRecord completeMaintenance(User actor, long maintenanceId, MaintenanceRecord.Outcome outcome,
                                                 EquipmentUnit.Condition condition, Double cost, String result) {
        MaintenanceRecord m = db.withConnection(c -> maintenance.findMaintenance(c, maintenanceId))
                .orElseThrow(() -> LabException.notFound("Mirëmbajtja #" + maintenanceId));
        if (m.status() != MaintenanceRecord.Status.OPEN) {
            throw LabException.conflict("Mirëmbajtja #" + maintenanceId + " është përfunduar tashmë");
        }
        if (cost != null && cost < 0) {
            throw LabException.badRequest("Kostoja nuk mund të jetë negative");
        }
        MaintenanceRecord.Outcome out = outcome == null ? MaintenanceRecord.Outcome.REPAIRED : outcome;
        EquipmentUnit.Condition cond = condition == null ? EquipmentUnit.Condition.GOOD : condition;
        if (out == MaintenanceRecord.Outcome.REPAIRED && cond == EquipmentUnit.Condition.DAMAGED) {
            throw LabException.badRequest("Një njësi e riparuar nuk mund të ketë gjendjen DAMAGED");
        }
        BigDecimal c0 = cost == null ? null : BigDecimal.valueOf(cost).setScale(2, RoundingMode.HALF_UP);
        EquipmentUnit unit = getUnit(m.unitId());
        long typeId = unit.typeId();
        LocalDateTime now = LocalDateTime.now(clock);

        MaintenanceRecord done = locks.withLock(typeId, () -> db.inTransaction(c -> {
            String res = Text.clean(result, 500);
            if (!maintenance.completeMaintenance(c, maintenanceId, actor.id(), now, c0,
                    (out == MaintenanceRecord.Outcome.REPAIRED ? "RIPARUAR" : "E PARIPARUESHME") + (res == null ? "" : ": " + res))) {
                throw LabException.conflict("Mirëmbajtja u përfundua ndërkohë");
            }
            if (out == MaintenanceRecord.Outcome.REPAIRED) {
                catalog.updateUnitStatusAndCondition(c, m.unitId(), EquipmentUnit.Status.MAINTENANCE,
                        EquipmentUnit.Status.AVAILABLE, cond);
            } else {
                catalog.updateUnitStatus(c, m.unitId(), EquipmentUnit.Status.MAINTENANCE, EquipmentUnit.Status.RETIRED);
            }
            if (m.damageReportId() != null) {
                maintenance.updateDamageStatus(c, m.damageReportId(), DamageReport.Status.RESOLVED);
            }
            audit.log(c, actor.id(), "MAINT_COMPLETE", "mirëmbajtja #" + maintenanceId + " → " + out, now);
            return maintenance.findMaintenance(c, maintenanceId).orElseThrow();
        }));
        if (out == MaintenanceRecord.Outcome.REPAIRED) {
            semaphores.release(typeId); // njësia u kthye në raft
        }
        return done;
    }

    public List<MaintenanceRecord> listMaintenance(boolean openOnly) {
        return db.withConnection(c -> maintenance.listMaintenance(c, openOnly));
    }

    public List<DamageReport> listDamage(DamageReport.Status status) {
        return db.withConnection(c -> maintenance.listDamage(c, status));
    }

    /** Historiku i plotë i një njësie: huazimet, dëmtimet, mirëmbajtjet. */
    public Map<String, Object> unitHistory(long unitId) {
        return db.withConnection(c -> {
            EquipmentUnit unit = catalog.findUnit(c, unitId)
                    .orElseThrow(() -> LabException.notFound("Njësia #" + unitId));
            return JsonWritable.fields("unit", unit, "loans", loans.listForUnit(c, unitId),
                    "damages", maintenance.listDamageForUnit(c, unitId),
                    "maintenance", maintenance.listMaintenanceForUnit(c, unitId));
        });
    }

    private EquipmentUnit getUnit(long unitId) {
        return db.withConnection(c -> catalog.findUnit(c, unitId))
                .orElseThrow(() -> LabException.notFound("Njësia #" + unitId));
    }
}
