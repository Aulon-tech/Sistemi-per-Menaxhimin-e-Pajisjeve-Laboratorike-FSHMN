package fshmn.lab.server;

import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.Log;
import fshmn.lab.rmi.LabRemote;
import fshmn.lab.server.db.DataSeeder;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.rmi.LabRmiService;
import fshmn.lab.server.security.PasswordHasher;
import fshmn.lab.server.service.BackgroundJobs;
import fshmn.lab.server.service.ServiceRegistry;

import java.rmi.RemoteException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Serveri qendror. Klientët komunikojnë me të vetëm nëpërmjet <b>Java RMI</b>.
 *
 * <h2>Arkitektura e thread-eve</h2>
 * <ul>
 *   <li><b>thread-et e RMI-së</b> – i krijon vetë RMI runtime: çdo thirrje e largët ekzekutohet në një
 *       thread të vetin, paralelisht me të tjerat. {@link LabRmiService} i kufizon me një Semaphore.</li>
 *   <li><b>rmi-callback-N</b> – pool i vogël që dërgon njoftimet live te klientët.</li>
 *   <li><b>lab-scheduler</b> – punë periodike (skadime, vonesa, sesione).</li>
 *   <li><b>main</b> – pas nisjes vetëm pret te një {@link CountDownLatch} derisa serveri të ndalet.</li>
 * </ul>
 */
public final class LabServer implements AutoCloseable {
    private final ServerConfig config;
    private final ServiceRegistry services;
    private final RequestDispatcher dispatcher;
    private final BackgroundJobs jobs;
    private final Instant startedAt = Instant.now();
    private final CountDownLatch stopped = new CountDownLatch(1);
    private volatile LabRmiService rmi;

    public LabServer(ServerConfig config, ServiceRegistry services) {
        this.config = config;
        this.services = services;
        this.dispatcher = new RequestDispatcher(services);
        this.dispatcher.setServerStats(this::stats);
        this.jobs = new BackgroundJobs(services);
    }

    /** Krijon RMI Registry, publikon shërbimin dhe nis punët e sfondit. */
    public synchronized void start() throws RemoteException {
        if (rmi != null) {
            return;
        }
        rmi = LabRmiService.start(dispatcher, services.sessions(), config.port(), config.maxCalls(),
                config.callTimeoutMs());
        jobs.start(Duration.ofMinutes(1));
        Log.info("Serveri është gati në portën %d (deri në %d thirrje njëkohësisht)", config.port(), config.maxCalls());
    }

    public int port() {
        return config.port();
    }

    public ServiceRegistry services() {
        return services;
    }

    public Map<String, Object> stats() {
        LabRmiService r = rmi;
        return JsonWritable.fields(
                "port", port(),
                "uptimeSeconds", Duration.between(startedAt, Instant.now()).toSeconds(),
                "totalRequests", dispatcher.requestCount(),
                "failedRequests", dispatcher.errorCount(),
                "activeSessions", services.sessions().activeCount(),
                "dbPoolFree", services.db().pool().availablePermits(),
                "dbPoolMax", services.db().pool().maxSize(),
                "typeLocks", services.locks().stats(),
                "semaphorePermitsByType", services.semaphores().snapshot(),
                "rmi", r == null ? null : r.stats(),
                "jvmThreads", Thread.activeCount());
    }

    public void awaitTermination() throws InterruptedException {
        stopped.await();
    }

    @Override
    public synchronized void close() {
        if (rmi == null) {
            return;
        }
        Log.info("Serveri po ndalet …");
        rmi.stop(); // pret thirrjet në vazhdim, pastaj heq shërbimin nga regjistri
        rmi = null;
        jobs.close();
        stopped.countDown();
        Log.info("Serveri u ndal.");
    }

    // ------------------------------------------------------------------ main

    public static void main(String[] args) throws Exception {
        ServerConfig cfg = ServerConfig.parse(args);
        Database db = cfg.inMemory()
                ? Database.inMemory("labdb")
                : Database.file(cfg.dbPath(), cfg.dbUser(), cfg.dbPassword(), cfg.dbPoolSize());
        db.initSchema();
        ServiceRegistry services = new ServiceRegistry(db, Clock.systemDefaultZone(), new PasswordHasher());
        DataSeeder.seed(services, cfg.demoData());

        LabServer server = new LabServer(cfg, services);
        try {
            server.start();
        } catch (RemoteException e) {
            System.err.println("Serveri nuk u nis: porta " + cfg.port() + " mund të jetë e zënë (" + e.getMessage()
                    + "). Provoni --port N.");
            db.close();
            System.exit(1);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            db.close();
        }, "lab-shutdown"));

        System.out.println();
        System.out.println("=====================================================================");
        System.out.println("  Sistemi për Menaxhimin e Pajisjeve Laboratorike – FSHMN");
        System.out.println("  Java RMI: rmi://localhost:" + cfg.port() + "/" + LabRemote.BINDING);
        System.out.println("  Databaza: " + db.url());
        System.out.println("  Klienti grafik:  .\\lab.ps1 gui localhost " + cfg.port());
        System.out.println("  Ndalimi: Ctrl+C");
        System.out.println("=====================================================================");
        server.awaitTermination();
    }
}
