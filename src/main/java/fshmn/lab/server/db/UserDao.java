package fshmn.lab.server.db;

import fshmn.lab.model.Role;
import fshmn.lab.model.User;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public final class UserDao {
    private static final String COLS = "id, username, full_name, email, role, active, created_at";

    /** Përdoruesi bashkë me hash-in e fjalëkalimit – përdoret vetëm brenda AuthService. */
    public record Credentials(User user, String passwordHash) {
    }

    static User map(ResultSet rs) throws SQLException {
        return new User(rs.getLong("id"), rs.getString("username"), rs.getString("full_name"),
                rs.getString("email"), Role.valueOf(rs.getString("role")), rs.getBoolean("active"),
                Jdbc.ldt(rs, "created_at"));
    }

    public long insert(Connection c, String username, String fullName, String email, Role role, String passwordHash,
                       LocalDateTime now) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO users(username, full_name, email, role, password_hash, active, created_at) "
                + "VALUES (?,?,?,?,?,TRUE,?)", username, fullName, email, role, passwordHash, now);
    }

    public Optional<Credentials> findCredentials(Connection c, String username) throws SQLException {
        return Jdbc.queryOne(c, "SELECT " + COLS + ", password_hash FROM users WHERE username = ?",
                rs -> new Credentials(map(rs), rs.getString("password_hash")), username);
    }

    public Optional<User> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, "SELECT " + COLS + " FROM users WHERE id = ?", UserDao::map, id);
    }

    public Optional<User> findByUsername(Connection c, String username) throws SQLException {
        return Jdbc.queryOne(c, "SELECT " + COLS + " FROM users WHERE username = ?", UserDao::map, username);
    }

    public List<User> list(Connection c) throws SQLException {
        return Jdbc.query(c, "SELECT " + COLS + " FROM users ORDER BY role, username", UserDao::map);
    }

    public void updatePassword(Connection c, long id, String hash) throws SQLException {
        Jdbc.update(c, "UPDATE users SET password_hash = ? WHERE id = ?", hash, id);
    }

    public boolean setActive(Connection c, long id, boolean active) throws SQLException {
        return Jdbc.update(c, "UPDATE users SET active = ? WHERE id = ?", active, id) == 1;
    }

    public long count(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM users");
    }
}
