package fshmn.lab;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/** Orë e kontrollueshme për teste (lejon "lëvizjen e kohës" përpara). Thread-safe. */
public final class MutableClock extends Clock {
    private final AtomicReference<Instant> now;
    private final ZoneId zone;

    public MutableClock(LocalDateTime start) {
        this.zone = ZoneId.systemDefault();
        this.now = new AtomicReference<>(start.atZone(zone).toInstant());
    }

    public void set(LocalDateTime t) {
        now.set(t.atZone(zone).toInstant());
    }

    public void advance(Duration d) {
        now.updateAndGet(i -> i.plus(d));
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(now.get(), zone);
    }

    @Override
    public Instant instant() {
        return now.get();
    }
}
