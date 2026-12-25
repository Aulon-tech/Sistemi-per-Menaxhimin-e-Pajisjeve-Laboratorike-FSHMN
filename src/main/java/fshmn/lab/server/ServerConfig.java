package fshmn.lab.server;

import fshmn.lab.rmi.LabRemote;

/**
 * Konfigurimi i serverit (nga argumentet e komandës dhe variablat e mjedisit).
 *
 * <pre>
 * --port N        porta e RMI Registry dhe e shërbimit (parazgjedhur 1099)
 * --db PATH       skedari i databazës H2 (parazgjedhur ./data/labdb)
 * --mem           databazë në memorie (humbet pas ndalimit)
 * --max-calls N   sa thirrje të largëta ekzekutohen njëkohësisht (parazgjedhur 64)
 * --pool N        madhësia e pool-it të lidhjeve me DB
 * --no-demo       mos mbush të dhëna demonstruese
 * </pre>
 * Fjalëkalimi i DB merret nga variabla e mjedisit LAB_DB_PASSWORD (jo nga kodi burimor).
 */
public record ServerConfig(int port, String dbPath, boolean inMemory, String dbUser, String dbPassword,
                           int dbPoolSize, int maxCalls, long callTimeoutMs, boolean demoData) {

    public static ServerConfig defaults() {
        return new ServerConfig(LabRemote.DEFAULT_PORT, "./data/labdb", false, "lab",
                System.getenv().getOrDefault("LAB_DB_PASSWORD", "lab-db-secret"), 10, 64, 5_000, true);
    }

    /** Konfigurim për testet: DB në memorie dhe portë e lirë e zgjedhur nga testi. */
    public static ServerConfig forTests(int port) {
        return new ServerConfig(port, null, true, "sa", "", 10, 32, 10_000, false);
    }

    /** Kopje me kufi tjetër thirrjesh të njëkohshme (për testin e mbingarkesës). */
    public ServerConfig withLimits(int maxCalls, long callTimeoutMs) {
        return new ServerConfig(port, dbPath, inMemory, dbUser, dbPassword, dbPoolSize, maxCalls, callTimeoutMs, demoData);
    }

    public static ServerConfig parse(String[] args) {
        ServerConfig d = defaults();
        int port = d.port();
        String db = d.dbPath();
        boolean mem = false;
        int maxCalls = d.maxCalls();
        int pool = d.dbPoolSize();
        boolean demo = true;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--db" -> db = args[++i];
                case "--mem" -> mem = true;
                case "--max-calls" -> maxCalls = Integer.parseInt(args[++i]);
                case "--pool" -> pool = Integer.parseInt(args[++i]);
                case "--no-demo" -> demo = false;
                case "--help", "-h" -> {
                    System.out.println("Përdorimi: java -jar lab-system.jar [--port N] [--db PATH] [--mem] "
                            + "[--max-calls N] [--pool N] [--no-demo]");
                    System.exit(0);
                }
                default -> throw new IllegalArgumentException("Argument i panjohur: " + args[i]);
            }
        }
        return new ServerConfig(port, db, mem, d.dbUser(), d.dbPassword(), pool, maxCalls, d.callTimeoutMs(), demo);
    }
}
