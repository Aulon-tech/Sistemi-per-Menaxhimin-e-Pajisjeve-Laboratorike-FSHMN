package fshmn.lab.server.concurrency;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Lock i veçantë (fair {@link ReentrantLock}) për ÇDO lloj pajisjeje.
 *
 * <p><b>Pse?</b> Rezervimi është operacion "kontrollo-pastaj-vepro" (check-then-act):
 * (1) gjej një njësi të lirë në interval, (2) fute rezervimin. Nëse dy thread-e i bëjnë
 * hapat paralelisht, të dy mund të shohin të njëjtën njësi të lirë → rezervim i dyfishtë
 * (race condition). Lock-u e bën këtë seksion kritik atomik.</p>
 *
 * <p><b>Pse për lloj e jo global?</b> Granularitet më i imët: rezervimet për "Mikroskop"
 * dhe "Oshiloskop" nuk ndikojnë njëra-tjetrën, prandaj ekzekutohen paralelisht.</p>
 *
 * <p><b>Fair</b> = thread-et marrin lock-un sipas radhës së ardhjes (FIFO), pa "starvation".
 * <b>tryLock me timeout</b> = asnjë thread nuk bllokohet përjetë (shmang deadlock-un).</p>
 */
public final class TypeLockManager {
    private final ConcurrentHashMap<Long, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final AtomicLong acquisitions = new AtomicLong();
    private final AtomicLong contentions = new AtomicLong();
    private final long timeoutMs;

    public TypeLockManager() {
        this(10_000);
    }

    public TypeLockManager(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    /** Ekzekuton veprimin duke mbajtur lock-un e llojit të dhënë. */
    public <T> T withLock(long typeId, Supplier<T> action) {
        // computeIfAbsent është atomik: për çdo typeId krijohet saktësisht NJË lock.
        ReentrantLock lock = locks.computeIfAbsent(typeId, id -> new ReentrantLock(true));
        if (lock.isLocked() && !lock.isHeldByCurrentThread()) {
            contentions.incrementAndGet();
        }
        boolean acquired;
        try {
            acquired = lock.tryLock(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LabException(ErrorCode.BUSY, "Kërkesa u ndërpre gjatë pritjes");
        }
        if (!acquired) {
            throw new LabException(ErrorCode.BUSY, "Burimi është i zënë nga kërkesa të tjera, provoni përsëri");
        }
        acquisitions.incrementAndGet();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    public void run(long typeId, Runnable action) {
        withLock(typeId, () -> {
            action.run();
            return null;
        });
    }

    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("locks", locks.size());
        m.put("acquisitions", acquisitions.get());
        m.put("contentions", contentions.get());
        long waiting = locks.values().stream().mapToLong(ReentrantLock::getQueueLength).sum();
        m.put("threadsWaitingNow", waiting);
        return m;
    }
}
