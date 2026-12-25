package fshmn.lab;

import fshmn.lab.common.Log;
import fshmn.lab.model.Role;
import fshmn.lab.model.User;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.security.PasswordHasher;
import fshmn.lab.server.service.ServiceRegistry;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

/** Mjedis i izoluar testimi: databazë e re në memorie + shërbimet + orë e kontrollueshme. */
public final class TestEnv implements AutoCloseable {
    public static final String PASSWORD = "Passw0rd";

    public final MutableClock clock;
    public final Database db;
    public final ServiceRegistry s;
    public final User admin;
    private Long labId;

    /** Ora fillestare: 1 dhjetor 2026, 08:00. */
    public TestEnv() {
        this(LocalDateTime.of(2026, 12, 1, 8, 0));
    }

    public TestEnv(LocalDateTime now) {
        Log.setEnabled(false);
        clock = new MutableClock(now);
        db = Database.inMemory("test_" + UUID.randomUUID().toString().replace("-", ""));
        db.initSchema();
        s = new ServiceRegistry(db, clock, new PasswordHasher(1_000)); // pak iteracione → teste të shpejta
        admin = s.auth().createUserInternal("admin", "Admin", null, Role.ADMIN, "admin123");
    }

    public User user(String username) {
        return user(username, Role.USER);
    }

    public User user(String username, Role role) {
        return s.auth().createUserInternal(username, "Test " + username, null, role, PASSWORD);
    }

    /** Krijon një lloj pajisjeje me numrin e dhënë të njësive. */
    public long type(String name, int units) {
        if (labId == null) {
            labId = s.catalog().createLab(admin, "Lab Test", "Ndërtesa A", "101", null).id();
        }
        long typeId = s.catalog().createType(admin, labId, name, "Test", null, 72).id();
        String prefix = name.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        for (int i = 1; i <= units; i++) {
            s.catalog().addUnit(admin, typeId, prefix + "-" + i, null, null, null, null);
        }
        return typeId;
    }

    /** Data në dhjetor 2026. */
    public static LocalDateTime at(int day, int hour) {
        return LocalDateTime.of(2026, 12, day, hour, 0);
    }

    @Override
    public void close() {
        db.close();
    }
}
