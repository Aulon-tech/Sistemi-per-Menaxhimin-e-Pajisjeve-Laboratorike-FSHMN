package fshmn.lab.server.service;

import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.model.EquipmentType;
import fshmn.lab.model.Loan;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.Jdbc;
import fshmn.lab.server.db.LoanDao;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Raportet e përdorimit, inventarit, mirëmbajtjes dhe vonesave. */
public final class ReportService {
    private final Database db;
    private final CatalogDao catalog;
    private final LoanDao loans;
    private final AuditDao audit;
    private final UnitSemaphores semaphores;
    private final Clock clock;

    public ReportService(Database db, CatalogDao catalog, LoanDao loans, AuditDao audit, UnitSemaphores semaphores,
                         Clock clock) {
        this.db = db;
        this.catalog = catalog;
        this.loans = loans;
        this.audit = audit;
        this.semaphores = semaphores;
        this.clock = clock;
    }

    /** Gjendja aktuale e inventarit për çdo lloj (sa në raft, të huazuara, në mirëmbajtje, të nxjerra). */
    public List<Map<String, Object>> inventory() {
        List<Map<String, Object>> rows = db.withConnection(c -> Jdbc.queryMaps(c, """
                SELECT t.id AS type_id, l.name AS lab, t.name AS type,
                       SUM(CASE WHEN u.status = 'AVAILABLE'   THEN 1 ELSE 0 END) AS available,
                       SUM(CASE WHEN u.status = 'ON_LOAN'     THEN 1 ELSE 0 END) AS on_loan,
                       SUM(CASE WHEN u.status = 'MAINTENANCE' THEN 1 ELSE 0 END) AS maintenance,
                       SUM(CASE WHEN u.status = 'RETIRED'     THEN 1 ELSE 0 END) AS retired,
                       SUM(CASE WHEN u.phys_condition = 'DAMAGED' AND u.status <> 'RETIRED' THEN 1 ELSE 0 END) AS damaged
                FROM equipment_types t
                JOIN laboratories l ON l.id = t.lab_id
                LEFT JOIN equipment_units u ON u.type_id = t.id
                GROUP BY t.id, l.name, t.name
                ORDER BY l.name, t.name
                """));
        for (Map<String, Object> r : rows) {
            r.put("semaphorePermits", semaphores.available(((Number) r.get("typeId")).longValue()));
        }
        return rows;
    }

    /**
     * Përdorimi sipas llojit për periudhën [from, to): numri i rezervimeve, anulimeve, mosparaqitjeve,
     * huazimeve, orët e përdorimit dhe shkalla e shfrytëzimit (%) = orë përdorimi / (njësi × orë periudhe).
     */
    public List<Map<String, Object>> usage(LocalDateTime from, LocalDateTime to) {
        checkPeriod(from, to);
        LocalDateTime now = LocalDateTime.now(clock);
        return db.withConnection(c -> {
            Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
            for (EquipmentType t : catalog.listTypes(c, null, null)) {
                rows.put(t.id(), JsonWritable.fields("typeId", t.id(), "lab", t.labName(), "type", t.name(),
                        "units", t.totalUnits(), "reservations", 0L, "cancelled", 0L, "expired", 0L, "loans", 0L,
                        "lateReturns", 0L, "hoursUsed", 0.0, "utilizationPct", 0.0));
            }
            Jdbc.forEach(c, """
                    SELECT type_id, COUNT(*) AS total,
                           SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END) AS cancelled,
                           SUM(CASE WHEN status = 'EXPIRED' THEN 1 ELSE 0 END) AS expired
                    FROM reservations WHERE start_time < ? AND end_time > ? GROUP BY type_id
                    """, rs -> {
                Map<String, Object> r = rows.get(rs.getLong("type_id"));
                if (r != null) {
                    r.put("reservations", rs.getLong("total"));
                    r.put("cancelled", rs.getLong("cancelled"));
                    r.put("expired", rs.getLong("expired"));
                }
            }, to, from);

            Map<Long, Long> minutes = new LinkedHashMap<>();
            for (Loan l : loans.listInRange(c, from, to, now)) {
                Map<String, Object> r = rows.get(l.typeId());
                if (r == null) {
                    continue;
                }
                r.merge("loans", 1L, (a, b) -> (Long) a + (Long) b);
                LocalDateTime end = l.returnedAt() != null ? l.returnedAt() : now;
                if ((l.returnedAt() != null && l.returnedAt().isAfter(l.dueAt()))
                        || (l.returnedAt() == null && now.isAfter(l.dueAt()))) {
                    r.merge("lateReturns", 1L, (a, b) -> (Long) a + (Long) b);
                }
                LocalDateTime s = l.borrowedAt().isAfter(from) ? l.borrowedAt() : from;
                LocalDateTime e = end.isBefore(to) ? end : to;
                if (e.isAfter(s)) {
                    minutes.merge(l.typeId(), Duration.between(s, e).toMinutes(), Long::sum);
                }
            }
            double periodHours = Duration.between(from, to).toMinutes() / 60.0;
            for (Map<String, Object> r : rows.values()) {
                long typeId = (Long) r.get("typeId");
                double hours = minutes.getOrDefault(typeId, 0L) / 60.0;
                int units = (Integer) r.get("units");
                double capacity = units * periodHours;
                r.put("hoursUsed", round1(hours));
                r.put("utilizationPct", capacity > 0 ? round1(hours / capacity * 100.0) : 0.0);
            }
            return new ArrayList<>(rows.values());
        });
    }

    /** Përdoruesit më aktivë në periudhë. */
    public List<Map<String, Object>> topUsers(LocalDateTime from, LocalDateTime to, int limit) {
        checkPeriod(from, to);
        LocalDateTime now = LocalDateTime.now(clock);
        int lim = Math.max(1, Math.min(limit, 100));
        return db.withConnection(c -> {
            List<Map<String, Object>> rows = Jdbc.queryMaps(c, """
                    SELECT us.username, us.full_name, us.role,
                      (SELECT COUNT(*) FROM reservations r WHERE r.user_id = us.id AND r.start_time >= ? AND r.start_time < ?) AS reservations,
                      (SELECT COUNT(*) FROM loans l WHERE l.user_id = us.id AND l.borrowed_at >= ? AND l.borrowed_at < ?) AS loans,
                      (SELECT COUNT(*) FROM loans l WHERE l.user_id = us.id AND l.borrowed_at >= ? AND l.borrowed_at < ?
                          AND ((l.returned_at IS NOT NULL AND l.returned_at > l.due_at)
                               OR (l.returned_at IS NULL AND l.due_at < ?))) AS late_returns,
                      (SELECT COUNT(*) FROM damage_reports d WHERE d.reported_by = us.id AND d.reported_at >= ? AND d.reported_at < ?) AS damage_reports
                    FROM users us
                    ORDER BY loans DESC, reservations DESC, us.username
                    LIMIT ?
                    """, from, to, from, to, from, to, now, from, to, lim);
            rows.removeIf(r -> ((Number) r.get("reservations")).longValue() == 0
                    && ((Number) r.get("loans")).longValue() == 0);
            return rows;
        });
    }

    /** Dëmtimet, mirëmbajtjet dhe kostot sipas llojit. */
    public List<Map<String, Object>> maintenance(LocalDateTime from, LocalDateTime to) {
        checkPeriod(from, to);
        return db.withConnection(c -> Jdbc.queryMaps(c, """
                SELECT t.name AS type,
                  (SELECT COUNT(*) FROM damage_reports d JOIN equipment_units u ON u.id = d.unit_id
                     WHERE u.type_id = t.id AND d.reported_at >= ? AND d.reported_at < ?) AS damages,
                  (SELECT COUNT(*) FROM maintenance_records m JOIN equipment_units u ON u.id = m.unit_id
                     WHERE u.type_id = t.id AND m.started_at >= ? AND m.started_at < ?) AS maintenances,
                  (SELECT COUNT(*) FROM maintenance_records m JOIN equipment_units u ON u.id = m.unit_id
                     WHERE u.type_id = t.id AND m.status = 'OPEN') AS open_now,
                  (SELECT COALESCE(SUM(m.cost), 0) FROM maintenance_records m JOIN equipment_units u ON u.id = m.unit_id
                     WHERE u.type_id = t.id AND m.finished_at >= ? AND m.finished_at < ?) AS total_cost
                FROM equipment_types t
                ORDER BY damages DESC, t.name
                """, from, to, from, to, from, to));
    }

    /** Huazimet me afat të kaluar që ende s'janë kthyer. */
    public List<Map<String, Object>> overdue() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Loan> list = db.withConnection(c -> loans.listOverdue(c, now));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Loan l : list) {
            out.add(JsonWritable.fields("loanId", l.id(), "username", l.username(), "type", l.typeName(),
                    "inventoryCode", l.inventoryCode(), "dueAt", l.dueAt(),
                    "hoursLate", round1(Duration.between(l.dueAt(), now).toMinutes() / 60.0)));
        }
        return out;
    }

    public List<Map<String, Object>> auditLog(int limit) {
        return db.withConnection(c -> audit.recent(c, Math.max(1, Math.min(limit, 500))));
    }

    private static void checkPeriod(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || !to.isAfter(from)) {
            throw LabException.badRequest("Periudha e raportit është e pavlefshme (duhet: nga < deri)");
        }
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
