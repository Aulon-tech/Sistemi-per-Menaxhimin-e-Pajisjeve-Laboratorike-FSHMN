package fshmn.lab.server.db;

import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Loan;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public final class LoanDao {

    private static final String SELECT = """
            SELECT l.id, l.reservation_id, l.unit_id, eu.inventory_code, eu.type_id, t.name AS type_name,
                   l.user_id, us.username, l.issued_by, l.borrowed_at, l.due_at, l.returned_at,
                   l.return_condition, l.notes, l.status
            FROM loans l
            JOIN equipment_units eu ON eu.id = l.unit_id
            JOIN equipment_types t ON t.id = eu.type_id
            JOIN users us ON us.id = l.user_id
            """;

    public long insert(Connection c, Long reservationId, long unitId, long userId, long issuedBy,
                       LocalDateTime borrowedAt, LocalDateTime dueAt) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO loans(reservation_id, unit_id, user_id, issued_by, borrowed_at, due_at, status) "
                + "VALUES (?,?,?,?,?,?,'OPEN')", reservationId, unitId, userId, issuedBy, borrowedAt, dueAt);
    }

    public Optional<Loan> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, SELECT + " WHERE l.id = ?", LoanDao::map, id);
    }

    public boolean markReturned(Connection c, long id, LocalDateTime returnedAt, EquipmentUnit.Condition condition,
                                String notes) throws SQLException {
        return Jdbc.update(c, "UPDATE loans SET status = 'RETURNED', returned_at = ?, return_condition = ?, notes = ? "
                + "WHERE id = ? AND status IN ('OPEN','OVERDUE')", returnedAt, condition, notes, id) == 1;
    }

    public List<Loan> listForUser(Connection c, long userId, boolean includeHistory) throws SQLException {
        String filter = includeHistory ? "" : " AND l.status <> 'RETURNED'";
        return Jdbc.query(c, SELECT + " WHERE l.user_id = ?" + filter + " ORDER BY l.borrowed_at DESC",
                LoanDao::map, userId);
    }

    public List<Loan> listOpen(Connection c) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE l.status <> 'RETURNED' ORDER BY l.due_at", LoanDao::map);
    }

    public List<Loan> listOverdue(Connection c, LocalDateTime now) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE l.status <> 'RETURNED' AND l.due_at < ? ORDER BY l.due_at",
                LoanDao::map, now);
    }

    public List<Loan> listForUnit(Connection c, long unitId) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE l.unit_id = ? ORDER BY l.borrowed_at DESC", LoanDao::map, unitId);
    }

    /** Huazimet që kanë qenë aktive (qoftë edhe pjesërisht) brenda [from, to). */
    public List<Loan> listInRange(Connection c, LocalDateTime from, LocalDateTime to, LocalDateTime now)
            throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE l.borrowed_at < ? AND COALESCE(l.returned_at, ?) > ?",
                LoanDao::map, to, now, from);
    }

    public int markOverdue(Connection c, LocalDateTime now) throws SQLException {
        return Jdbc.update(c, "UPDATE loans SET status = 'OVERDUE' WHERE status = 'OPEN' AND due_at < ?", now);
    }

    static Loan map(ResultSet rs) throws SQLException {
        String cond = rs.getString("return_condition");
        return new Loan(rs.getLong("id"), Jdbc.nullableLong(rs, "reservation_id"), rs.getLong("unit_id"),
                rs.getString("inventory_code"), rs.getLong("type_id"), rs.getString("type_name"),
                rs.getLong("user_id"), rs.getString("username"), Jdbc.nullableLong(rs, "issued_by"),
                Jdbc.ldt(rs, "borrowed_at"), Jdbc.ldt(rs, "due_at"), Jdbc.ldt(rs, "returned_at"),
                cond == null ? null : EquipmentUnit.Condition.valueOf(cond), rs.getString("notes"),
                Loan.Status.valueOf(rs.getString("status")));
    }
}
