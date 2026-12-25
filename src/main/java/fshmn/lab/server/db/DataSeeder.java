package fshmn.lab.server.db;

import fshmn.lab.common.Log;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Role;
import fshmn.lab.server.service.ServiceRegistry;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Mbush databazën me llogarinë e administratorit dhe (opsionalisht) me të dhëna demonstruese. */
public final class DataSeeder {
    private DataSeeder() {
    }

    public static void seed(ServiceRegistry s, boolean demo) {
        Database db = s.db();
        if (db.withConnection(c -> s.userDao().count(c)) == 0) {
            String pw = System.getenv().getOrDefault("LAB_ADMIN_PASSWORD", "admin123");
            s.auth().createUserInternal("admin", "Administratori i Sistemit", "admin@fshmn.example", Role.ADMIN, pw);
            Log.warn("U krijua llogaria 'admin'. NDRYSHONI fjalëkalimin pas hyrjes së parë!");
        }
        if (!demo || db.withConnection(c -> s.catalogDao().countLabs(c)) > 0) {
            return;
        }
        Log.info("Po mbushet databaza me të dhëna demonstruese …");
        user(s, "teknik", "Teknik Laboratori", Role.TECHNICIAN, "teknik123");
        user(s, "prof", "Prof. Dr. Arben Krasniqi", Role.USER, "prof12345");
        for (int i = 1; i <= 5; i++) {
            user(s, "student" + i, "Student " + i, Role.USER, "student123");
        }

        CatalogDao cat = s.catalogDao();
        db.inTransaction(c -> {
            long fiz = cat.insertLab(c, "Laboratori i Fizikës", "FSHMN – Ndërtesa kryesore", "105",
                    "Elektronikë, optikë dhe matje");
            long kim = cat.insertLab(c, "Laboratori i Kimisë", "FSHMN – Ndërtesa kryesore", "210",
                    "Kimi analitike dhe organike");
            long bio = cat.insertLab(c, "Laboratori i Biologjisë", "FSHMN – Ndërtesa kryesore", "305",
                    "Mikrobiologji dhe biologji qelizore");
            long inf = cat.insertLab(c, "Laboratori i Informatikës", "FSHMN – Ndërtesa e re", "012",
                    "Sisteme të ngulitura dhe IoT");

            type(c, cat, fiz, "Oshiloskop digjital", "Elektronikë", "Oshiloskop 2-kanalësh 100 MHz", 8, "FIZ-OSH", 3);
            type(c, cat, fiz, "Multimetër digjital", "Matje", "Multimetër me rang automatik", 72, "FIZ-MUL", 5);
            type(c, cat, fiz, "Gjenerator funksionesh", "Elektronikë", "Gjenerator sinjalesh 0–20 MHz", 8, "FIZ-GJE", 2);
            type(c, cat, kim, "Spektrofotometër UV-Vis", "Analizë", "Spektrofotometër 190–1100 nm", 6, "KIM-SPE", 1);
            type(c, cat, kim, "pH-metër", "Matje", "pH-metër laboratorik me elektrodë", 48, "KIM-PHM", 4);
            type(c, cat, kim, "Centrifugë laboratorike", "Përgatitje mostrash", "Deri në 6000 rpm", 6, "KIM-CEN", 2);
            type(c, cat, bio, "Mikroskop optik", "Mikroskopi", "Mikroskop binokular 40x–1000x", 8, "BIO-MIK", 2);
            type(c, cat, bio, "Inkubator", "Kultivim", "Inkubator 37°C, 50 L", 168, "BIO-INK", 1);
            type(c, cat, inf, "Raspberry Pi 4 Kit", "IoT", "RPi 4 (4GB) me sensorë", 168, "INF-RPI", 6);
            type(c, cat, inf, "Arduino Uno Kit", "IoT", "Arduino Uno + breadboard + komponentë", 168, "INF-ARD", 8);

            new AuditDao().log(c, null, "SEED", "të dhëna demonstruese", LocalDateTime.now(s.clock()));
            return null;
        });
        s.reloadSemaphores();
    }

    private static void user(ServiceRegistry s, String username, String name, Role role, String pw) {
        if (s.auth().findByUsername(username).isEmpty()) {
            s.auth().createUserInternal(username, name, username + "@fshmn.example", role, pw);
        }
    }

    private static void type(java.sql.Connection c, CatalogDao cat, long labId, String name, String category,
                             String desc, int maxHours, String codePrefix, int units) throws java.sql.SQLException {
        long typeId = cat.insertType(c, labId, name, category, desc, maxHours);
        for (int i = 1; i <= units; i++) {
            cat.insertUnit(c, typeId, String.format("%s-%03d", codePrefix, i), "SN-" + codePrefix + "-" + (1000 + i),
                    EquipmentUnit.Status.AVAILABLE, EquipmentUnit.Condition.GOOD, LocalDate.of(2024, 9, 1), null);
        }
    }
}
