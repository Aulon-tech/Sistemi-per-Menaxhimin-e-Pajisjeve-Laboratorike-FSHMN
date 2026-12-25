package fshmn.lab.server.service;

import fshmn.lab.common.Log;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Punë periodike në thread të veçantë ({@link ScheduledExecutorService}):
 * skadimi i rezervimeve të pamarra, shënimi i huazimeve të vonuara, pastrimi i sesioneve.
 */
public final class BackgroundJobs implements AutoCloseable {
    private final ServiceRegistry services;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "lab-scheduler");
        t.setDaemon(true);
        return t;
    });

    public BackgroundJobs(ServiceRegistry services) {
        this.services = services;
    }

    public void start(Duration period) {
        scheduler.scheduleAtFixedRate(this::runOnce, period.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
    }

    public void runOnce() {
        try {
            services.reservations().expireNoShows();
            services.loans().markOverdue();
            int s = services.sessions().removeExpired();
            if (s > 0) {
                Log.info("U pastruan %d sesione të skaduara", s);
            }
        } catch (RuntimeException e) {
            // Një përjashtim i pakapur do ta ndalonte përgjithmonë detyrën periodike.
            Log.error("Gabim në punët e sfondit", e);
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }
}
