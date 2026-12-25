package fshmn.lab.common;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Logger i thjeshtë që shfaq edhe emrin e thread-it — i dobishëm për të demonstruar
 * se kërkesat trajtohen paralelisht nga thread-e të ndryshme.
 */
public final class Log {
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static volatile boolean enabled = true;

    private Log() {
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static void info(String fmt, Object... args) {
        print("INFO", fmt, args);
    }

    public static void warn(String fmt, Object... args) {
        print("WARN", fmt, args);
    }

    public static void error(String msg, Throwable t) {
        print("ERROR", "%s: %s", msg, t);
    }

    private static void print(String level, String fmt, Object... args) {
        if (!enabled) {
            return;
        }
        String msg = args.length == 0 ? fmt : String.format(fmt, args);
        System.out.printf("%s %-5s [%s] %s%n", LocalTime.now().format(F), level,
                Thread.currentThread().getName(), msg);
    }
}
