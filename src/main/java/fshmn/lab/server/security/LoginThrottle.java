package fshmn.lab.server.security;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mbrojtje nga brute-force: pas N tentimeve të dështuara radhazi, llogaria bllokohet përkohësisht.
 * {@code ConcurrentHashMap.compute} është atomik për çdo çelës — numërimi është i saktë edhe
 * kur shumë thread-e tentojnë njëkohësisht.
 */
public final class LoginThrottle {
    private record State(int failures, Instant lockedUntil) {
    }

    private final ConcurrentHashMap<String, State> states = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration lockDuration;

    public LoginThrottle(int maxFailures, Duration lockDuration) {
        this.maxFailures = maxFailures;
        this.lockDuration = lockDuration;
    }

    public void checkAllowed(String key, Instant now) {
        State s = states.get(key);
        if (s != null && s.lockedUntil() != null && now.isBefore(s.lockedUntil())) {
            long secs = Math.max(1, Duration.between(now, s.lockedUntil()).toSeconds());
            throw new LabException(ErrorCode.TOO_MANY_ATTEMPTS, "Llogaria është bllokuar përkohësisht pas "
                    + maxFailures + " tentimeve të dështuara. Provoni pas " + secs + " sekondash.");
        }
    }

    public void recordFailure(String key, Instant now) {
        states.compute(key, (k, s) -> {
            int failures = (s == null ? 0 : s.failures()) + 1;
            if (failures >= maxFailures) {
                return new State(0, now.plus(lockDuration));
            }
            return new State(failures, null);
        });
    }

    public void recordSuccess(String key) {
        states.remove(key);
    }
}
