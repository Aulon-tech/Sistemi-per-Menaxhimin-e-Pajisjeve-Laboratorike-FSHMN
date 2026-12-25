package fshmn.lab.server.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Regjistri i auditimit: kush bëri çfarë dhe kur (siguri dhe gjurmueshmëri). */
public final class AuditDao {

    public void log(Connection c, Long userId, String action, String details, LocalDateTime at) throws SQLException {
        String d = details != null && details.length() > 1000 ? details.substring(0, 1000) : details;
        Jdbc.update(c, "INSERT INTO audit_log(user_id, action, details, created_at) VALUES (?,?,?,?)",
                userId, action, d, at);
    }

    public List<Map<String, Object>> recent(Connection c, int limit) throws SQLException {
        return Jdbc.queryMaps(c, "SELECT a.id, a.created_at, u.username, a.action, a.details FROM audit_log a "
                + "LEFT JOIN users u ON u.id = a.user_id ORDER BY a.id DESC LIMIT ?", limit);
    }
}
