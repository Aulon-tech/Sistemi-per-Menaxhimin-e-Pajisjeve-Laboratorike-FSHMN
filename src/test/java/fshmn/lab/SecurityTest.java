package fshmn.lab;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.model.Role;
import fshmn.lab.server.db.Jdbc;
import fshmn.lab.server.security.PasswordHasher;
import fshmn.lab.server.security.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Siguria: autentikimi, fjalëkalimet, sesionet")
class SecurityTest {
    private TestEnv env;

    @BeforeEach
    void setUp() {
        env = new TestEnv();
        env.user("student1");
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    @Test
    @DisplayName("Identifikimi i suksesshëm krijon sesion të vlefshëm")
    void loginOk() {
        Session s = env.s.auth().login("Student1", TestEnv.PASSWORD, "test");
        assertNotNull(s.token());
        assertTrue(s.token().length() >= 40);
        assertEquals("student1", env.s.sessions().validate(s.token()).user().username());
    }

    @Test
    @DisplayName("Fjalëkalim i gabuar / përdorues inekzistent → UNAUTHORIZED me të njëjtin mesazh")
    void wrongCredentials() {
        LabException a = assertThrows(LabException.class, () -> env.s.auth().login("student1", "gabim123", "t"));
        LabException b = assertThrows(LabException.class, () -> env.s.auth().login("nukekziston", "gabim123", "t"));
        assertEquals(ErrorCode.UNAUTHORIZED, a.code());
        assertEquals(a.getMessage(), b.getMessage(), "mesazhi nuk duhet të zbulojë nëse përdoruesi ekziston");
    }

    @Test
    @DisplayName("Pas 5 tentimeve të dështuara llogaria bllokohet përkohësisht")
    void bruteForceLockout() {
        for (int i = 0; i < 5; i++) {
            assertThrows(LabException.class, () -> env.s.auth().login("student1", "gabim123", "t"));
        }
        LabException locked = assertThrows(LabException.class,
                () -> env.s.auth().login("student1", TestEnv.PASSWORD, "t"));
        assertEquals(ErrorCode.TOO_MANY_ATTEMPTS, locked.code());
        env.clock.advance(Duration.ofSeconds(61));
        assertNotNull(env.s.auth().login("student1", TestEnv.PASSWORD, "t"));
    }

    @Test
    @DisplayName("Fjalëkalimet ruhen si hash PBKDF2 me salt, jo në tekst të qartë")
    void passwordsAreHashed() {
        String hash = env.db.withConnection(c -> Jdbc.queryOne(c,
                "SELECT password_hash FROM users WHERE username = 'student1'", rs -> rs.getString(1))).orElseThrow();
        assertTrue(hash.startsWith("pbkdf2-sha256$"));
        assertFalse(hash.contains(TestEnv.PASSWORD));

        PasswordHasher h = new PasswordHasher(1000);
        String h1 = h.hash("Sekret123".toCharArray());
        String h2 = h.hash("Sekret123".toCharArray());
        assertNotEquals(h1, h2, "salt-i duhet të jetë i ndryshëm");
        assertTrue(h.verify("Sekret123".toCharArray(), h1));
        assertFalse(h.verify("sekret123".toCharArray(), h1));
        assertFalse(h.verify("x".toCharArray(), "format-i-gabuar"));
    }

    @Test
    @DisplayName("Sesioni skadon pas 30 minutash mosaktiviteti")
    void sessionExpiry() {
        Session s = env.s.auth().login("student1", TestEnv.PASSWORD, "t");
        env.clock.advance(Duration.ofMinutes(29));
        env.s.sessions().validate(s.token()); // rifreskon aktivitetin
        env.clock.advance(Duration.ofMinutes(31));
        assertEquals(ErrorCode.UNAUTHORIZED,
                assertThrows(LabException.class, () -> env.s.sessions().validate(s.token())).code());
    }

    @Test
    @DisplayName("Politika e fjalëkalimit dhe validimi i emrit të përdoruesit")
    void passwordPolicy() {
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.auth().createUser(env.admin, "test2", "T", null, Role.USER, "short1")).code());
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.auth().createUser(env.admin, "test2", "T", null, Role.USER, "vetemshkronja")).code());
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () ->
                env.s.auth().createUser(env.admin, "a'; DROP TABLE users;--", "T", null, Role.USER, "Passw0rd")).code());
        assertEquals(ErrorCode.CONFLICT, assertThrows(LabException.class, () ->
                env.s.auth().createUser(env.admin, "student1", "T", null, Role.USER, "Passw0rd")).code());
    }

    @Test
    @DisplayName("Çaktivizimi i përdoruesit ia mbyll sesionet dhe ndalon hyrjen")
    void deactivateUser() {
        Session s = env.s.auth().login("student1", TestEnv.PASSWORD, "t");
        env.s.auth().setActive(env.admin, s.user().id(), false);
        assertThrows(LabException.class, () -> env.s.sessions().validate(s.token()));
        assertThrows(LabException.class, () -> env.s.auth().login("student1", TestEnv.PASSWORD, "t"));
    }

    @Test
    @DisplayName("Ndryshimi i fjalëkalimit kërkon fjalëkalimin aktual")
    void changePassword() {
        var u = env.s.auth().login("student1", TestEnv.PASSWORD, "t").user();
        assertThrows(LabException.class, () -> env.s.auth().changePassword(u, "gabim", "Ri12345678"));
        env.s.auth().changePassword(u, TestEnv.PASSWORD, "Ri12345678");
        assertNotNull(env.s.auth().login("student1", "Ri12345678", "t"));
    }
}
