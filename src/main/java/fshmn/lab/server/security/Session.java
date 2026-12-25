package fshmn.lab.server.security;

import fshmn.lab.model.User;

import java.time.Duration;
import java.time.Instant;

/** Sesion i autentikuar. Thread-safe: lastAccess është volatile (lexohet/shkruhet nga thread-e të ndryshme). */
public final class Session {
    private final String token;
    private final User user;
    private final Instant createdAt;
    private volatile Instant lastAccess;

    Session(String token, User user, Instant now) {
        this.token = token;
        this.user = user;
        this.createdAt = now;
        this.lastAccess = now;
    }

    public String token() {
        return token;
    }

    public User user() {
        return user;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastAccess() {
        return lastAccess;
    }

    void touch(Instant now) {
        lastAccess = now;
    }

    boolean isExpired(Instant now, Duration idleTimeout) {
        return lastAccess.plus(idleTimeout).isBefore(now);
    }
}
