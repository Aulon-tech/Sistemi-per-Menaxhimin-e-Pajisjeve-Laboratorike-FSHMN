package fshmn.lab.server.concurrency;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Një {@link Semaphore} numërues për çdo lloj pajisjeje.
 *
 * <p>Numri i lejeve (permits) = numri i njësive të atij lloji që janë FIZIKISHT në raft
 * (status AVAILABLE). Çdo huazim merr një leje ({@code tryAcquire}), çdo kthim e liron
 * ({@code release}). Kështu, edhe nëse 100 kërkesa huazimi vijnë njëkohësisht për një
 * lloj me 2 njësi, vetëm 2 kalojnë; të tjerat refuzohen menjëherë pa prekur databazën.</p>
 *
 * <p>Invariant: availablePermits(lloji) == numri i njësive AVAILABLE (përveç huazimeve "në fluturim").
 * Ruhet nga: shtimi i njësisë (+1), huazimi (-1), kthimi në gjendje të mirë (+1),
 * dërgimi në mirëmbajtje nga rafti (-1), përfundimi i riparimit (+1).</p>
 */
public final class UnitSemaphores {
    private final ConcurrentHashMap<Long, Semaphore> byType = new ConcurrentHashMap<>();

    /** (Ri)inicializon semaforët nga gjendja aktuale në databazë. */
    public synchronized void reset(Map<Long, Integer> onShelfByType) {
        byType.clear();
        onShelfByType.forEach((typeId, n) -> byType.put(typeId, new Semaphore(n, true)));
    }

    private Semaphore of(long typeId) {
        return byType.computeIfAbsent(typeId, id -> new Semaphore(0, true));
    }

    /** Provon të marrë një leje brenda kohës së dhënë; kthen false nëse nuk ka njësi në raft. */
    public boolean tryAcquire(long typeId, long timeoutMs) {
        try {
            return of(typeId).tryAcquire(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void release(long typeId) {
        of(typeId).release();
    }

    public int available(long typeId) {
        return of(typeId).availablePermits();
    }

    public Map<Long, Integer> snapshot() {
        Map<Long, Integer> m = new TreeMap<>();
        byType.forEach((k, v) -> m.put(k, v.availablePermits()));
        return m;
    }
}
