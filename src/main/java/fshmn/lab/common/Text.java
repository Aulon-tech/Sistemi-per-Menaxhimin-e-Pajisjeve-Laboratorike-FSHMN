package fshmn.lab.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Ndihmës për tekstin: pastrim të hyrjeve dhe formatim të datave për shfaqje. */
public final class Text {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private Text() {
    }

    /** Heq hapësirat, kthen null për tekst bosh dhe e shkurton në gjatësinë maksimale. */
    public static String clean(String s, int maxLength) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > maxLength ? t.substring(0, maxLength) : t;
    }

    public static String fmt(LocalDateTime t) {
        return t == null ? "-" : t.format(DISPLAY);
    }
}
