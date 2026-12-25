package fshmn.lab.server.service;

import fshmn.lab.server.concurrency.TypeLockManager;
import fshmn.lab.server.concurrency.UnitSemaphores;
import fshmn.lab.server.db.AuditDao;
import fshmn.lab.server.db.CatalogDao;
import fshmn.lab.server.db.Database;
import fshmn.lab.server.db.LoanDao;
import fshmn.lab.server.db.MaintenanceDao;
import fshmn.lab.server.db.ReservationDao;
import fshmn.lab.server.db.UserDao;
import fshmn.lab.server.security.PasswordHasher;
import fshmn.lab.server.security.SessionManager;

import java.time.Clock;
import java.time.Duration;

/** Lidh (wiring) të gjitha komponentet e serverit: DAO-t, mekanizmat e sinkronizimit dhe shërbimet. */
public final class ServiceRegistry {
    private final Database db;
    private final Clock clock;
    private final UserDao userDao = new UserDao();
    private final CatalogDao catalogDao = new CatalogDao();
    private final ReservationDao reservationDao = new ReservationDao();
    private final LoanDao loanDao = new LoanDao();
    private final MaintenanceDao maintenanceDao = new MaintenanceDao();
    private final AuditDao auditDao = new AuditDao();

    private final TypeLockManager locks = new TypeLockManager();
    private final UnitSemaphores semaphores = new UnitSemaphores();
    private final SessionManager sessions;

    private final AuthService auth;
    private final CatalogService catalog;
    private final ReservationService reservations;
    private final LoanService loans;
    private final MaintenanceService maintenance;
    private final ReportService reports;

    public ServiceRegistry(Database db, Clock clock, PasswordHasher hasher) {
        this.db = db;
        this.clock = clock;
        this.sessions = new SessionManager(clock, Duration.ofMinutes(30));
        this.auth = new AuthService(db, userDao, auditDao, hasher, sessions, clock);
        this.reservations = new ReservationService(db, catalogDao, reservationDao, auditDao, locks, semaphores, clock);
        this.catalog = new CatalogService(db, catalogDao, auditDao, locks, semaphores, reservations, clock);
        this.loans = new LoanService(db, catalogDao, reservationDao, loanDao, maintenanceDao, auditDao, locks,
                semaphores, reservations, clock);
        this.maintenance = new MaintenanceService(db, catalogDao, loanDao, maintenanceDao, auditDao, locks,
                semaphores, reservations, clock);
        this.reports = new ReportService(db, catalogDao, loanDao, auditDao, semaphores, clock);
        reloadSemaphores();
    }

    /** Sinkronizon semaforët me numrin real të njësive në raft (në nisje ose pas seed-imit). */
    public void reloadSemaphores() {
        semaphores.reset(db.withConnection(catalogDao::onShelfCountByType));
    }

    public Database db() {
        return db;
    }

    public Clock clock() {
        return clock;
    }

    public UserDao userDao() {
        return userDao;
    }

    public CatalogDao catalogDao() {
        return catalogDao;
    }

    public ReservationDao reservationDao() {
        return reservationDao;
    }

    public TypeLockManager locks() {
        return locks;
    }

    public UnitSemaphores semaphores() {
        return semaphores;
    }

    public SessionManager sessions() {
        return sessions;
    }

    public AuthService auth() {
        return auth;
    }

    public CatalogService catalog() {
        return catalog;
    }

    public ReservationService reservations() {
        return reservations;
    }

    public LoanService loans() {
        return loans;
    }

    public MaintenanceService maintenance() {
        return maintenance;
    }

    public ReportService reports() {
        return reports;
    }
}
