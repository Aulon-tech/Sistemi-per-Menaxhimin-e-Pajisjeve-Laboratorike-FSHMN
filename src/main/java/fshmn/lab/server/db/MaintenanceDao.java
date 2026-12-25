package fshmn.lab.server.db;

import fshmn.lab.model.DamageReport;
import fshmn.lab.model.MaintenanceRecord;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Qasja në raportet e dëmtimeve dhe regjistrimet e mirëmbajtjes. */
public final class MaintenanceDao {

    private static final String DAMAGE_SELECT = """
            SELECT d.id, d.unit_id, eu.inventory_code, d.loan_id, d.reported_by, us.username AS reporter,
                   d.description, d.severity, d.reported_at, d.status
            FROM damage_reports d
            JOIN equipment_units eu ON eu.id = d.unit_id
            JOIN users us ON us.id = d.reported_by
            """;

    private static final String MAINT_SELECT = """
            SELECT m.id, m.unit_id, eu.inventory_code, m.damage_report_id, m.kind, m.description, m.technician_id,
                   us.username AS technician, m.started_at, m.finished_at, m.cost, m.status, m.result
            FROM maintenance_records m
            JOIN equipment_units eu ON eu.id = m.unit_id
            LEFT JOIN users us ON us.id = m.technician_id
            """;

    // ------------------------------------------------------------ dëmtimet

    public long insertDamage(Connection c, long unitId, Long loanId, long reportedBy, String description,
                             DamageReport.Severity severity, LocalDateTime at) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO damage_reports(unit_id, loan_id, reported_by, description, severity, "
                + "reported_at, status) VALUES (?,?,?,?,?,?,'OPEN')", unitId, loanId, reportedBy, description, severity, at);
    }

    public Optional<DamageReport> findDamage(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, DAMAGE_SELECT + " WHERE d.id = ?", MaintenanceDao::mapDamage, id);
    }

    public List<DamageReport> listDamage(Connection c, DamageReport.Status status) throws SQLException {
        if (status == null) {
            return Jdbc.query(c, DAMAGE_SELECT + " ORDER BY d.reported_at DESC", MaintenanceDao::mapDamage);
        }
        return Jdbc.query(c, DAMAGE_SELECT + " WHERE d.status = ? ORDER BY d.reported_at DESC",
                MaintenanceDao::mapDamage, status);
    }

    public List<DamageReport> listDamageForUnit(Connection c, long unitId) throws SQLException {
        return Jdbc.query(c, DAMAGE_SELECT + " WHERE d.unit_id = ? ORDER BY d.reported_at DESC",
                MaintenanceDao::mapDamage, unitId);
    }

    public void updateDamageStatus(Connection c, long id, DamageReport.Status status) throws SQLException {
        Jdbc.update(c, "UPDATE damage_reports SET status = ? WHERE id = ?", status, id);
    }

    // ------------------------------------------------------------ mirëmbajtja

    public long insertMaintenance(Connection c, long unitId, Long damageReportId, MaintenanceRecord.Kind kind,
                                  String description, Long technicianId, LocalDateTime startedAt) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO maintenance_records(unit_id, damage_report_id, kind, description, "
                        + "technician_id, started_at, status) VALUES (?,?,?,?,?,?,'OPEN')",
                unitId, damageReportId, kind, description, technicianId, startedAt);
    }

    public Optional<MaintenanceRecord> findMaintenance(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, MAINT_SELECT + " WHERE m.id = ?", MaintenanceDao::mapMaintenance, id);
    }

    public List<MaintenanceRecord> listMaintenance(Connection c, boolean openOnly) throws SQLException {
        String filter = openOnly ? " WHERE m.status = 'OPEN'" : "";
        return Jdbc.query(c, MAINT_SELECT + filter + " ORDER BY m.started_at DESC", MaintenanceDao::mapMaintenance);
    }

    public List<MaintenanceRecord> listMaintenanceForUnit(Connection c, long unitId) throws SQLException {
        return Jdbc.query(c, MAINT_SELECT + " WHERE m.unit_id = ? ORDER BY m.started_at DESC",
                MaintenanceDao::mapMaintenance, unitId);
    }

    public boolean completeMaintenance(Connection c, long id, long technicianId, LocalDateTime finishedAt,
                                       BigDecimal cost, String result) throws SQLException {
        return Jdbc.update(c, "UPDATE maintenance_records SET status = 'DONE', finished_at = ?, cost = ?, result = ?, "
                        + "technician_id = COALESCE(technician_id, ?) WHERE id = ? AND status = 'OPEN'",
                finishedAt, cost, result, technicianId, id) == 1;
    }

    // ------------------------------------------------------------ mapping

    static DamageReport mapDamage(ResultSet rs) throws SQLException {
        return new DamageReport(rs.getLong("id"), rs.getLong("unit_id"), rs.getString("inventory_code"),
                Jdbc.nullableLong(rs, "loan_id"), rs.getLong("reported_by"), rs.getString("reporter"),
                rs.getString("description"), DamageReport.Severity.valueOf(rs.getString("severity")),
                Jdbc.ldt(rs, "reported_at"), DamageReport.Status.valueOf(rs.getString("status")));
    }

    static MaintenanceRecord mapMaintenance(ResultSet rs) throws SQLException {
        return new MaintenanceRecord(rs.getLong("id"), rs.getLong("unit_id"), rs.getString("inventory_code"),
                Jdbc.nullableLong(rs, "damage_report_id"), MaintenanceRecord.Kind.valueOf(rs.getString("kind")),
                rs.getString("description"), Jdbc.nullableLong(rs, "technician_id"), rs.getString("technician"),
                Jdbc.ldt(rs, "started_at"), Jdbc.ldt(rs, "finished_at"), rs.getBigDecimal("cost"),
                MaintenanceRecord.Status.valueOf(rs.getString("status")), rs.getString("result"));
    }
}
