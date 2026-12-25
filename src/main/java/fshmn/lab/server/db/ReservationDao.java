package fshmn.lab.server.db;

import fshmn.lab.model.Reservation;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Qasja në rezervime. Logjika kryesore e konflikteve të intervaleve:
 * dy intervale [s1,e1) dhe [s2,e2) mbivendosen nëse s1 &lt; e2 DHE e1 &gt; s2.
 * Intervalet ngjitur (10:00–12:00 dhe 12:00–14:00) NUK konsiderohen konflikt.
 */
public final class ReservationDao {

    private static final String SELECT = """
            SELECT r.id, r.user_id, us.username, r.type_id, t.name AS type_name, r.unit_id, eu.inventory_code,
                   r.start_time, r.end_time, r.status, r.purpose, r.created_at
            FROM reservations r
            JOIN users us ON us.id = r.user_id
            JOIN equipment_types t ON t.id = r.type_id
            JOIN equipment_units eu ON eu.id = r.unit_id
            """;

    /** Statuset që "zënë" një njësi në kohë. */
    private static final String BLOCKING = "('ACTIVE','IN_USE')";

    private static String freeUnitSql(boolean onShelfOnly, boolean count) {
        return (count ? "SELECT COUNT(*)" : "SELECT u.id")
                + " FROM equipment_units u WHERE u.type_id = ? AND "
                + (onShelfOnly ? "u.status = 'AVAILABLE'" : "u.status IN ('AVAILABLE','ON_LOAN')")
                + " AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.unit_id = u.id AND r.status IN " + BLOCKING
                + " AND r.id <> ? AND r.start_time < ? AND r.end_time > ?)"
                + (count ? "" : " ORDER BY u.id LIMIT 1");
    }

    /**
     * Gjen një njësi të llojit që NUK ka asnjë rezervim aktiv që mbivendoset me [start,end).
     *
     * @param excludeReservationId rezervim që injorohet (p.sh. vetë rezervimi që po rishpërndahet), -1 për asnjë
     * @param onShelfOnly          vetëm njësi fizikisht në raft (për marrjen e menjëhershme)
     */
    public Optional<Long> findFreeUnit(Connection c, long typeId, LocalDateTime start, LocalDateTime end,
                                       long excludeReservationId, boolean onShelfOnly) throws SQLException {
        return Jdbc.queryOne(c, freeUnitSql(onShelfOnly, false), rs -> rs.getLong(1),
                typeId, excludeReservationId, end, start);
    }

    public int countFreeUnits(Connection c, long typeId, LocalDateTime start, LocalDateTime end) throws SQLException {
        return (int) Jdbc.count(c, freeUnitSql(false, true), typeId, -1L, end, start);
    }

    public boolean userHasOverlap(Connection c, long userId, long typeId, LocalDateTime start, LocalDateTime end)
            throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM reservations WHERE user_id = ? AND type_id = ? AND status IN "
                + BLOCKING + " AND start_time < ? AND end_time > ?", userId, typeId, end, start) > 0;
    }

    public long countActiveForUser(Connection c, long userId) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM reservations WHERE user_id = ? AND status IN " + BLOCKING, userId);
    }

    public long insert(Connection c, long userId, long typeId, long unitId, LocalDateTime start, LocalDateTime end,
                       String purpose, LocalDateTime createdAt) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO reservations(user_id, type_id, unit_id, start_time, end_time, status, "
                        + "purpose, created_at) VALUES (?,?,?,?,?,'ACTIVE',?,?)",
                userId, typeId, unitId, start, end, purpose, createdAt);
    }

    public Optional<Reservation> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, SELECT + " WHERE r.id = ?", ReservationDao::map, id);
    }

    /** Përditësim i kushtëzuar i statusit — kthen false nëse statusi ishte ndryshuar ndërkohë. */
    public boolean updateStatus(Connection c, long id, Reservation.Status expected, Reservation.Status next)
            throws SQLException {
        return Jdbc.update(c, "UPDATE reservations SET status = ? WHERE id = ? AND status = ?", next, id, expected) == 1;
    }

    public void updateUnit(Connection c, long id, long unitId) throws SQLException {
        Jdbc.update(c, "UPDATE reservations SET unit_id = ? WHERE id = ?", unitId, id);
    }

    public List<Reservation> listForUser(Connection c, long userId, boolean includeHistory) throws SQLException {
        String filter = includeHistory ? "" : " AND r.status IN " + BLOCKING;
        return Jdbc.query(c, SELECT + " WHERE r.user_id = ?" + filter + " ORDER BY r.start_time DESC",
                ReservationDao::map, userId);
    }

    public List<Reservation> listForType(Connection c, long typeId, LocalDateTime from, LocalDateTime to)
            throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE r.type_id = ? AND r.status IN " + BLOCKING
                + " AND r.start_time < ? AND r.end_time > ? ORDER BY r.start_time, eu.inventory_code",
                ReservationDao::map, typeId, to, from);
    }

    /** Rezervimet ACTIVE të ardhshme të një njësie (për rishpërndarje kur njësia shkon në mirëmbajtje). */
    public List<Reservation> listActiveForUnit(Connection c, long unitId, LocalDateTime from) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE r.unit_id = ? AND r.status = 'ACTIVE' AND r.end_time > ? "
                + "ORDER BY r.start_time", ReservationDao::map, unitId, from);
    }

    /** Rezervimet që nuk u morën brenda periudhës së tolerancës → EXPIRED. */
    public int expireNoShows(Connection c, LocalDateTime startedBefore) throws SQLException {
        return Jdbc.update(c, "UPDATE reservations SET status = 'EXPIRED' WHERE status = 'ACTIVE' AND start_time < ?",
                startedBefore);
    }

    /** Rezervimet e të gjithë përdoruesve (për stafin): ato në fuqi, ose 300 të fundit me historik. */
    public List<Reservation> listAll(Connection c, boolean includeHistory) throws SQLException {
        return Jdbc.query(c, SELECT + (includeHistory ? " ORDER BY r.start_time DESC LIMIT 300"
                : " WHERE r.status IN " + BLOCKING + " ORDER BY r.start_time, r.id"), ReservationDao::map);
    }

    public List<Reservation> listAllBlocking(Connection c) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE r.status IN " + BLOCKING + " ORDER BY r.unit_id, r.start_time",
                ReservationDao::map);
    }

    static Reservation map(ResultSet rs) throws SQLException {
        return new Reservation(rs.getLong("id"), rs.getLong("user_id"), rs.getString("username"),
                rs.getLong("type_id"), rs.getString("type_name"), rs.getLong("unit_id"),
                rs.getString("inventory_code"), Jdbc.ldt(rs, "start_time"), Jdbc.ldt(rs, "end_time"),
                Reservation.Status.valueOf(rs.getString("status")), rs.getString("purpose"),
                Jdbc.ldt(rs, "created_at"));
    }
}
