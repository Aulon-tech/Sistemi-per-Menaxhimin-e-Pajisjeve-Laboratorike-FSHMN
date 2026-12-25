package fshmn.lab.server.db;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Pika hyrëse në databazë: menaxhon pool-in e lidhjeve, inicializimin e skemës dhe transaksionet.
 */
public final class Database implements AutoCloseable {
    private static final long ACQUIRE_TIMEOUT_MS = 5_000;

    private final String url;
    private final ConnectionPool pool;

    public Database(String url, String user, String password, int poolSize) {
        this.url = url;
        this.pool = new ConnectionPool(url, user, password, poolSize);
    }

    /** Databazë në memorie (për teste / demonstrim). */
    public static Database inMemory(String name) {
        return new Database("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "", 10);
    }

    /** Databazë në skedar (p.sh. "./data/labdb" → ./data/labdb.mv.db). */
    public static Database file(String path, String user, String password, int poolSize) {
        return new Database("jdbc:h2:file:" + path, user, password, poolSize);
    }

    public String url() {
        return url;
    }

    public ConnectionPool pool() {
        return pool;
    }

    /** Krijon tabelat nga skedari schema.sql (idempotent: CREATE ... IF NOT EXISTS). */
    public void initSchema() {
        String script = loadResource("/schema.sql");
        withConnection(c -> {
            try (Statement st = c.createStatement()) {
                for (String sql : splitStatements(script)) {
                    st.execute(sql);
                }
            }
            return null;
        });
    }

    /** Ekzekuton punën me një lidhje në modalitetin auto-commit. */
    public <T> T withConnection(SqlWork<T> work) {
        Connection c = null;
        try {
            c = pool.acquire(ACQUIRE_TIMEOUT_MS);
            return work.run(c);
        } catch (SQLException e) {
            throw translate(e);
        } finally {
            pool.release(c);
        }
    }

    /**
     * Ekzekuton punën brenda një transaksioni ACID: commit nëse gjithçka shkon mirë,
     * rollback nëse hidhet çfarëdo përjashtimi.
     */
    public <T> T inTransaction(SqlWork<T> work) {
        Connection c = null;
        try {
            c = pool.acquire(ACQUIRE_TIMEOUT_MS);
            c.setAutoCommit(false);
            T result = work.run(c);
            c.commit();
            return result;
        } catch (SQLException e) {
            rollback(c);
            throw translate(e);
        } catch (RuntimeException | Error e) {
            rollback(c);
            throw e;
        } finally {
            if (c != null) {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // lidhja do të mbyllet nga pool-i
                }
            }
            pool.release(c);
        }
    }

    private static void rollback(Connection c) {
        if (c == null) {
            return;
        }
        try {
            c.rollback();
        } catch (SQLException e) {
            Log.warn("Rollback dështoi: %s", e.getMessage());
        }
    }

    /** Përkthen gabimet SQL në gabime të kuptueshme të domenit (pa zbuluar detaje të brendshme). */
    static RuntimeException translate(SQLException e) {
        String state = e.getSQLState();
        if (state != null) {
            switch (state) {
                case "23505":
                    return new LabException(ErrorCode.CONFLICT,
                            "Ekziston tashmë një regjistrim me këtë vlerë unike (emër/kod inventari/përdorues)", e);
                case "23503":
                case "23506":
                    return new LabException(ErrorCode.BAD_REQUEST,
                            "Referencë drejt një regjistrimi që nuk ekziston", e);
                case "23513":
                case "23514":
                    return new LabException(ErrorCode.BAD_REQUEST, "Të dhënat shkelin një rregull të databazës", e);
                case "22001":
                    return new LabException(ErrorCode.BAD_REQUEST, "Një nga vlerat është shumë e gjatë", e);
                case "HYT00":
                    return new LabException(ErrorCode.BUSY, "Databaza është e zënë, provoni përsëri", e);
                default:
                    break;
            }
        }
        Log.error("Gabim SQL", e);
        return new LabException(ErrorCode.INTERNAL, "Gabim në databazë", e);
    }

    static List<String> splitStatements(String script) {
        StringBuilder clean = new StringBuilder();
        for (String line : script.split("\\R")) {
            String t = line.strip();
            if (!t.startsWith("--")) {
                clean.append(line).append('\n');
            }
        }
        List<String> out = new ArrayList<>();
        for (String part : clean.toString().split(";")) {
            if (!part.isBlank()) {
                out.add(part.strip());
            }
        }
        return out;
    }

    private static String loadResource(String name) {
        try (InputStream in = Database.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Mungon burimi " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Nuk u lexua " + name, e);
        }
    }

    @Override
    public void close() {
        if (url.contains(":mem:")) {
            try {
                withConnection(c -> {
                    try (Statement st = c.createStatement()) {
                        st.execute("SHUTDOWN");
                    }
                    return null;
                });
            } catch (RuntimeException ignored) {
                // tashmë e mbyllur
            }
        }
        pool.close();
    }
}
