package fshmn.lab.client;

import fshmn.lab.common.Message;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shfaq listat si tabela në konsolë dhe i eksporton në CSV. */
public final class TablePrinter {
    private static final Pattern ISO_DT = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?$");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final int MAX_WIDTH = 38;

    private TablePrinter() {
    }

    static void print(PrintStream out, List<Message> rows, String[] keys, String[] headers) {
        if (rows.isEmpty()) {
            out.println("  (asnjë rezultat)");
            return;
        }
        int[] w = new int[keys.length];
        for (int i = 0; i < keys.length; i++) {
            w[i] = headers[i].length();
            for (Message r : rows) {
                w[i] = Math.min(MAX_WIDTH, Math.max(w[i], format(r.get(keys[i])).length()));
            }
        }
        StringBuilder sep = new StringBuilder("  ");
        StringBuilder head = new StringBuilder("  ");
        for (int i = 0; i < keys.length; i++) {
            head.append(pad(headers[i], w[i])).append(" | ");
            sep.append("-".repeat(w[i])).append("-+-");
        }
        out.println(head);
        out.println(sep);
        for (Message r : rows) {
            StringBuilder line = new StringBuilder("  ");
            for (int i = 0; i < keys.length; i++) {
                line.append(pad(format(r.get(keys[i])), w[i])).append(" | ");
            }
            out.println(line);
        }
        out.println("  Gjithsej: " + rows.size());
    }

    public static Path exportCsv(String name, List<Message> rows, String[] keys, String[] headers) throws IOException {
        Path dir = Path.of("raporte");
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Path file = dir.resolve(name + "_" + stamp + ".csv");
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write('﻿'); // BOM që Excel të njohë UTF-8 (ë, ç)
            w.write(String.join(";", headers));
            w.write("\r\n");
            for (Message r : rows) {
                for (int i = 0; i < keys.length; i++) {
                    if (i > 0) {
                        w.write(';');
                    }
                    w.write(csv(format(r.get(keys[i]))));
                }
                w.write("\r\n");
            }
        }
        return file.toAbsolutePath();
    }

    public static String format(Object v) {
        if (v == null) {
            return "-";
        }
        if (v instanceof Double d) {
            return String.format(Locale.ROOT, "%.1f", d);
        }
        if (v instanceof Boolean b) {
            return b ? "po" : "jo";
        }
        String s = v.toString();
        if (ISO_DT.matcher(s).matches()) {
            return LocalDateTime.parse(s).format(DISPLAY);
        }
        return s;
    }

    private static String pad(String s, int width) {
        if (s.length() > width) {
            return s.substring(0, width - 1) + "~";
        }
        return s + " ".repeat(width - s.length());
    }

    private static String csv(String s) {
        if (s.contains(";") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
