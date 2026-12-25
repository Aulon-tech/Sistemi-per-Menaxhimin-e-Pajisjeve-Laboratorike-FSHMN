package fshmn.lab.server.service;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;
import fshmn.lab.common.Text;
import fshmn.lab.model.Role;
import fshmn.lab.model.User;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.UserDao;
import fshmn.lab.server.security.LoginThrottle;
import fshmn.lab.server.security.PasswordHasher;
import fshmn.lab.server.security.Session;
import fshmn.lab.server.security.SessionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Autentikimi, menaxhimi i përdoruesve dhe i fjalëkalimeve. */
public final class AuthService {
    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9._-]{3,40}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final Database db;
    private final UserDao users;
    private final AuditDao audit;
    private final PasswordHasher hasher;
    private final SessionManager sessions;
    private final LoginThrottle throttle;
    private final Clock clock;
    /** Hash "bedel" – verifikohet edhe kur përdoruesi s'ekziston, që koha e përgjigjes të mos zbulojë emrat. */
    private final String dummyHash;

    public AuthService(Database db, UserDao users, AuditDao audit, PasswordHasher hasher, SessionManager sessions,
                       Clock clock) {
        this.db = db;
        this.users = users;
        this.audit = audit;
        this.hasher = hasher;
        this.sessions = sessions;
        this.clock = clock;
        this.throttle = new LoginThrottle(5, Duration.ofMinutes(1));
        this.dummyHash = hasher.hash("dummy-Password-1".toCharArray());
    }

    public Session login(String username, String password, String remoteAddress) {
        String key = normalize(username);
        throttle.checkAllowed(key, clock.instant());

        Optional<UserDao.Credentials> creds = db.withConnection(c -> users.findCredentials(c, key));
        boolean ok;
        if (creds.isPresent()) {
            ok = hasher.verify(password.toCharArray(), creds.get().passwordHash()) && creds.get().user().active();
        } else {
            hasher.verify(password.toCharArray(), dummyHash);
            ok = false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!ok) {
            throttle.recordFailure(key, clock.instant());
            Long uid = creds.map(cr -> cr.user().id()).orElse(null);
            db.withConnection(c -> {
                audit.log(c, uid, "LOGIN_FAILED", "username=" + key + ", ip=" + remoteAddress, now);
                return null;
            });
            Log.warn("Identifikim i dështuar për '%s' nga %s", key, remoteAddress);
            throw new LabException(ErrorCode.UNAUTHORIZED, "Emri i përdoruesit ose fjalëkalimi është i gabuar");
        }
        throttle.recordSuccess(key);
        User user = creds.get().user();
        Session session = sessions.create(user);
        db.withConnection(c -> {
            audit.log(c, user.id(), "LOGIN", "ip=" + remoteAddress, now);
            return null;
        });
        Log.info("U identifikua '%s' (%s) nga %s", user.username(), user.role(), remoteAddress);
        return session;
    }

    public void logout(Session session) {
        sessions.invalidate(session.token());
        db.withConnection(c -> {
            audit.log(c, session.user().id(), "LOGOUT", null, LocalDateTime.now(clock));
            return null;
        });
    }

    /** Krijim përdoruesi nga administratori. */
    public User createUser(User actor, String username, String fullName, String email, Role role, String password) {
        User created = createUserInternal(username, fullName, email, role, password);
        db.withConnection(c -> {
            audit.log(c, actor.id(), "USER_CREATE", created.username() + " (" + role + ")", LocalDateTime.now(clock));
            return null;
        });
        return created;
    }

    /** Krijim përdoruesi pa aktor (p.sh. nga seeder-i në nisje). */
    public User createUserInternal(String username, String fullName, String email, Role role, String password) {
        String u = normalize(username);
        if (!USERNAME.matcher(u).matches()) {
            throw LabException.badRequest("Emri i përdoruesit duhet të ketë 3–40 karaktere: shkronja, shifra, . _ -");
        }
        String name = Text.clean(fullName, 120);
        if (name == null) {
            throw LabException.badRequest("Emri i plotë është i detyrueshëm");
        }
        String mail = Text.clean(email, 120);
        if (mail != null && !EMAIL.matcher(mail).matches()) {
            throw LabException.badRequest("Email-i nuk është në format të vlefshëm");
        }
        validatePasswordPolicy(password);
        String hash = hasher.hash(password.toCharArray());
        return db.inTransaction(c -> {
            long id = users.insert(c, u, name, mail, role, hash, LocalDateTime.now(clock));
            return users.findById(c, id).orElseThrow();
        });
    }

    public void changePassword(User actor, String oldPassword, String newPassword) {
        UserDao.Credentials creds = db.withConnection(c -> users.findCredentials(c, actor.username()))
                .orElseThrow(() -> LabException.notFound("Përdoruesi"));
        if (!hasher.verify(oldPassword.toCharArray(), creds.passwordHash())) {
            throw new LabException(ErrorCode.UNAUTHORIZED, "Fjalëkalimi aktual është i gabuar");
        }
        validatePasswordPolicy(newPassword);
        String hash = hasher.hash(newPassword.toCharArray());
        db.inTransaction(c -> {
            users.updatePassword(c, actor.id(), hash);
            audit.log(c, actor.id(), "PASSWORD_CHANGE", null, LocalDateTime.now(clock));
            return null;
        });
    }

    public User setActive(User actor, long userId, boolean active) {
        if (actor.id() == userId && !active) {
            throw LabException.conflict("Nuk mund ta çaktivizoni llogarinë tuaj");
        }
        User u = db.inTransaction(c -> {
            if (!users.setActive(c, userId, active)) {
                throw LabException.notFound("Përdoruesi #" + userId);
            }
            audit.log(c, actor.id(), active ? "USER_ACTIVATE" : "USER_DEACTIVATE", "user #" + userId,
                    LocalDateTime.now(clock));
            return users.findById(c, userId).orElseThrow();
        });
        if (!active) {
            sessions.invalidateUser(userId);
        }
        return u;
    }

    public List<User> listUsers() {
        return db.withConnection(users::list);
    }

    public Optional<User> findByUsername(String username) {
        return db.withConnection(c -> users.findByUsername(c, normalize(username)));
    }

    /** Politika: 8–128 karaktere, të paktën një shkronjë dhe një shifër. */
    static void validatePasswordPolicy(String password) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw LabException.badRequest("Fjalëkalimi duhet të ketë 8–128 karaktere");
        }
        boolean letter = password.chars().anyMatch(Character::isLetter);
        boolean digit = password.chars().anyMatch(Character::isDigit);
        if (!letter || !digit) {
            throw LabException.badRequest("Fjalëkalimi duhet të përmbajë të paktën një shkronjë dhe një shifër");
        }
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }
}
