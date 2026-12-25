package fshmn.lab.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Pool i thjeshtë dhe thread-safe i lidhjeve me databazën.
 *
 * <ul>
 *   <li>{@link Semaphore} kufizon numrin total të lidhjeve të njëkohshme (maxSize).</li>
 *   <li>{@link BlockingQueue} mban lidhjet e lira për ripërdorim.</li>
 * </ul>
 * Kështu thread-et e shumta të serverit nuk hapin lidhje pa kontroll.
 */
public final class ConnectionPool implements AutoCloseable {
    private final String url;
    private final String user;
    private final String password;
    private final int maxSize;
    private final Semaphore permits;
    private final BlockingQueue<Connection> idle = new LinkedBlockingQueue<>();
    private final Set<Connection> all = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public ConnectionPool(String url, String user, String password, int maxSize) {
        if (maxSize < 1) {
            throw new IllegalArgumentException("maxSize duhet >= 1");
        }
        this.url = url;
        this.user = user;
        this.password = password;
        this.maxSize = maxSize;
        this.permits = new Semaphore(maxSize, true);
    }

    public Connection acquire(long timeoutMs) throws SQLException {
        if (closed) {
            throw new SQLException("Pool-i i lidhjeve është mbyllur");
        }
        try {
            if (!permits.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw new SQLException("Timeout: nuk ka lidhje të lira me databazën", "HYT00");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Thread-i u ndërpre gjatë pritjes për lidhje", e);
        }
        try {
            Connection c = idle.poll();
            while (c != null && c.isClosed()) {
                all.remove(c);
                c = idle.poll();
            }
            if (c == null) {
                c = DriverManager.getConnection(url, user, password);
                all.add(c);
            }
            return c;
        } catch (SQLException | RuntimeException e) {
            permits.release();
            throw e;
        }
    }

    public void release(Connection c) {
        if (c == null) {
            return;
        }
        try {
            if (closed || c.isClosed()) {
                all.remove(c);
                closeQuietly(c);
            } else {
                if (!c.getAutoCommit()) {
                    c.rollback();
                    c.setAutoCommit(true);
                }
                idle.offer(c);
            }
        } catch (SQLException e) {
            all.remove(c);
            closeQuietly(c);
        } finally {
            permits.release();
        }
    }

    public int availablePermits() {
        return permits.availablePermits();
    }

    public int maxSize() {
        return maxSize;
    }

    @Override
    public void close() {
        closed = true;
        for (Connection c : all) {
            closeQuietly(c);
        }
        all.clear();
        idle.clear();
    }

    private static void closeQuietly(Connection c) {
        try {
            c.close();
        } catch (SQLException ignored) {
            // lidhja tashmë jo e vlefshme
        }
    }
}
