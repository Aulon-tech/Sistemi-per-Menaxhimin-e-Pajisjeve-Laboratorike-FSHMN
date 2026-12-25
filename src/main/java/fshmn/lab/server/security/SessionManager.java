package fshmn.lab.server.security;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.model.User;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Menaxhon sesionet aktive. {@link ConcurrentHashMap} lejon që shumë thread-e klientësh
 * të validojnë token-at njëkohësisht pa bllokim global.
 * Token-i: 256 bit nga {@link SecureRandom} (i paparashikueshëm).
 */
public final class SessionManager {
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final Duration idleTimeout;

    public SessionManager(Clock clock, Duration idleTimeout) {
        this.clock = clock;
        this.idleTimeout = idleTimeout;
    }

    public Session create(User user) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Session s = new Session(token, user, clock.instant());
        sessions.put(token, s);
        return s;
    }

    public Session validate(String token) {
        if (token == null || token.isBlank()) {
            throw new LabException(ErrorCode.UNAUTHORIZED, "Duhet të identifikoheni (LOGIN) para këtij veprimi");
        }
        Session s = sessions.get(token);
        if (s == null) {
            throw new LabException(ErrorCode.UNAUTHORIZED, "Sesion i pavlefshëm ose i skaduar – identifikohuni përsëri");
        }
        Instant now = clock.instant();
        if (s.isExpired(now, idleTimeout)) {
            sessions.remove(token, s);
            throw new LabException(ErrorCode.UNAUTHORIZED, "Sesioni skadoi për shkak të mosaktivitetit – identifikohuni përsëri");
        }
        s.touch(now);
        return s;
    }

    /**
     * Përdoruesi i një sesioni ende të vlefshëm, ose bosh. Ndryshe nga {@link #validate}, nuk e zgjat sesionin:
     * marrja e një njoftimi live nuk është aktivitet i përdoruesit.
     */
    public Optional<User> activeUser(String token) {
        Session s = token == null ? null : sessions.get(token);
        return s == null || s.isExpired(clock.instant(), idleTimeout) ? Optional.empty() : Optional.of(s.user());
    }

    public void invalidate(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    public void invalidateUser(long userId) {
        sessions.values().removeIf(s -> s.user().id() == userId);
    }

    public int removeExpired() {
        Instant now = clock.instant();
        int before = sessions.size();
        sessions.values().removeIf(s -> s.isExpired(now, idleTimeout));
        return before - sessions.size();
    }

    public int activeCount() {
        return sessions.size();
    }
}
