package fshmn.lab.server.service;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Text;
import fshmn.lab.model.EquipmentType;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Laboratory;
import fshmn.lab.model.User;
import fshmn.lab.server.concurrency.TypeLockManager;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Katalogu i laboratorëve, llojeve të pajisjeve dhe njësive fizike (inventari). */
public final class CatalogService {
    private final Database db;
    private final CatalogDao catalog;
    private final AuditDao audit;
    private final TypeLockManager locks;
    private final UnitSemaphores semaphores;
    private final ReservationService reservationService;
    private final Clock clock;

    public CatalogService(Database db, CatalogDao catalog, AuditDao audit, TypeLockManager locks,
                          UnitSemaphores semaphores, ReservationService reservationService, Clock clock) {
        this.db = db;
        this.catalog = catalog;
        this.audit = audit;
        this.locks = locks;
        this.semaphores = semaphores;
        this.reservationService = reservationService;
        this.clock = clock;
    }

    // ------------------------------------------------------------ laboratorët

    public List<Laboratory> listLabs() {
        return db.withConnection(catalog::listLabs);
    }

    public Laboratory createLab(User actor, String name, String building, String room, String description) {
        String n = required(name, 120, "Emri i laboratorit");
        return db.inTransaction(c -> {
            long id = catalog.insertLab(c, n, Text.clean(building, 120), Text.clean(room, 40), Text.clean(description, 500));
            audit.log(c, actor.id(), "LAB_CREATE", n, LocalDateTime.now(clock));
            return catalog.findLab(c, id).orElseThrow();
        });
    }

    // ------------------------------------------------------------ llojet

    public List<EquipmentType> listTypes(Long labId, String search) {
        return db.withConnection(c -> catalog.listTypes(c, labId, search));
    }

    public EquipmentType getType(long typeId) {
        return db.withConnection(c -> catalog.findType(c, typeId))
                .orElseThrow(() -> LabException.notFound("Lloji i pajisjes #" + typeId));
    }

    public Map<String, Object> typeDetails(long typeId) {
        return db.withConnection(c -> {
            EquipmentType t = catalog.findType(c, typeId)
                    .orElseThrow(() -> LabException.notFound("Lloji i pajisjes #" + typeId));
            return JsonWritable.fields("type", t, "units", catalog.listUnits(c, typeId),
                    "semaphorePermits", semaphores.available(typeId));
        });
    }

    public EquipmentType createType(User actor, long labId, String name, String category, String description,
                                    int maxLoanHours) {
        String n = required(name, 120, "Emri i llojit");
        if (maxLoanHours < 1 || maxLoanHours > 720) {
            throw LabException.badRequest("Kohëzgjatja maksimale e huazimit duhet të jetë 1–720 orë");
        }
        EquipmentType t = db.inTransaction(c -> {
            catalog.findLab(c, labId).orElseThrow(() -> LabException.notFound("Laboratori #" + labId));
            long id = catalog.insertType(c, labId, n, Text.clean(category, 60), Text.clean(description, 1000), maxLoanHours);
            audit.log(c, actor.id(), "TYPE_CREATE", n + " (lab #" + labId + ")", LocalDateTime.now(clock));
            return catalog.findType(c, id).orElseThrow();
        });
        // semafori i llojit krijohet automatikisht me 0 leje (ende s'ka njësi)
        return t;
    }

    // ------------------------------------------------------------ njësitë

    public List<EquipmentUnit> listUnits(long typeId) {
        return db.withConnection(c -> catalog.listUnits(c, typeId));
    }

    public EquipmentUnit addUnit(User actor, long typeId, String inventoryCode, String serialNo,
                                 EquipmentUnit.Condition condition, LocalDate acquiredOn, String notes) {
        String code = required(inventoryCode, 40, "Kodi i inventarit").toUpperCase();
        EquipmentUnit.Condition cond = condition == null ? EquipmentUnit.Condition.NEW : condition;
        if (cond == EquipmentUnit.Condition.DAMAGED) {
            throw LabException.badRequest("Një njësi e re nuk mund të regjistrohet si e dëmtuar");
        }
        getType(typeId);
        EquipmentUnit unit = locks.withLock(typeId, () -> db.inTransaction(c -> {
            long id = catalog.insertUnit(c, typeId, code, Text.clean(serialNo, 80), EquipmentUnit.Status.AVAILABLE,
                    cond, acquiredOn, Text.clean(notes, 500));
            audit.log(c, actor.id(), "UNIT_ADD", code + " (lloji #" + typeId + ")", LocalDateTime.now(clock));
            return catalog.findUnit(c, id).orElseThrow();
        }));
        semaphores.release(typeId); // një njësi e re në raft → +1 leje
        return unit;
    }

    /** Nxjerr një njësi nga përdorimi përgjithmonë; rezervimet e saj rishpërndahen. */
    public Map<String, Object> retireUnit(User actor, long unitId, String reason) {
        EquipmentUnit unit = db.withConnection(c -> catalog.findUnit(c, unitId))
                .orElseThrow(() -> LabException.notFound("Njësia #" + unitId));
        if (unit.status() == EquipmentUnit.Status.ON_LOAN) {
            throw LabException.conflict("Njësia është e huazuar; nxirreni nga përdorimi pasi të kthehet");
        }
        if (unit.status() == EquipmentUnit.Status.RETIRED) {
            throw LabException.conflict("Njësia është nxjerrë tashmë nga përdorimi");
        }
        long typeId = unit.typeId();
        boolean fromShelf = unit.status() == EquipmentUnit.Status.AVAILABLE;
        if (fromShelf && !semaphores.tryAcquire(typeId, 0)) {
            throw new LabException(ErrorCode.BUSY, "Njësitë po huazohen në këtë moment, provoni përsëri");
        }
        try {
            return locks.withLock(typeId, () -> db.inTransaction(c -> {
                if (!catalog.updateUnitStatus(c, unitId, unit.status(), EquipmentUnit.Status.RETIRED)) {
                    throw LabException.conflict("Statusi i njësisë u ndryshua ndërkohë");
                }
                ReservationService.ReassignOutcome ro =
                        reservationService.reassignFutureReservations(c, actor.id(), typeId, unitId);
                audit.log(c, actor.id(), "UNIT_RETIRE", unit.inventoryCode() + ": " + Text.clean(reason, 300),
                        LocalDateTime.now(clock));
                return JsonWritable.fields("unit", catalog.findUnit(c, unitId).orElseThrow(),
                        "reservationsReassigned", ro.reassigned(), "reservationsCancelled", ro.cancelled());
            }));
        } catch (RuntimeException e) {
            if (fromShelf) {
                semaphores.release(typeId);
            }
            throw e;
        }
    }

    private static String required(String value, int max, String label) {
        String v = Text.clean(value, max);
        if (v == null) {
            throw LabException.badRequest(label + " është i detyrueshëm");
        }
        return v;
    }
}
