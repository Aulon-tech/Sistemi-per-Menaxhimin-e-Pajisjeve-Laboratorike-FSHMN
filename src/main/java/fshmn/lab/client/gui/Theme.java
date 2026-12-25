package fshmn.lab.client.gui;

import javax.swing.BorderFactory;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Tema vizuale e klientit grafik: ngjyrat, shkronjat dhe përkthimi i vlerave teknike (enum) në shqip.
 * Gjithë pamja merr ngjyrat nga këtu, që ndërfaqja të jetë e njëtrajtshme.
 */
final class Theme {
    private Theme() {
    }

    // ---- ngjyrat bazë
    static final Color BG = new Color(0xF3F5F9);
    static final Color SURFACE = Color.WHITE;
    static final Color BORDER = new Color(0xE2E7EF);
    static final Color TEXT = new Color(0x1E293B);
    static final Color MUTED = new Color(0x64748B);
    static final Color PRIMARY = new Color(0x2563EB);
    static final Color PRIMARY_HOVER = new Color(0x1D4ED8);
    static final Color PRIMARY_SOFT = new Color(0xE8EFFD);
    static final Color SIDEBAR = new Color(0x0F172A);
    static final Color SIDEBAR_HOVER = new Color(0x1E293B);
    static final Color SIDEBAR_TEXT = new Color(0xCBD5E1);
    static final Color SUCCESS = new Color(0x15803D);
    static final Color SUCCESS_SOFT = new Color(0xDCFCE7);
    static final Color WARNING = new Color(0xB45309);
    static final Color WARNING_SOFT = new Color(0xFEF3C7);
    static final Color DANGER = new Color(0xB91C1C);
    static final Color DANGER_SOFT = new Color(0xFEE2E2);
    static final Color NEUTRAL_SOFT = new Color(0xEEF1F5);
    static final Color ROW_ALT = new Color(0xF8FAFC);
    static final Color ROW_SELECTED = new Color(0xDBE7FE);

    static final String FONT_FAMILY = pickFont();

    static Font font(int style, float size) {
        return new Font(FONT_FAMILY, style, Math.round(size));
    }

    static final Font BODY = font(Font.PLAIN, 13);
    static final Font BODY_BOLD = font(Font.BOLD, 13);
    static final Font SMALL = font(Font.PLAIN, 12);
    static final Font H1 = font(Font.BOLD, 21);
    static final Font H2 = font(Font.BOLD, 16);

    private static String pickFont() {
        String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        for (String f : new String[]{"Segoe UI", "Inter", "Helvetica Neue", "Arial"}) {
            if (Arrays.asList(available).contains(f)) {
                return f;
            }
        }
        return Font.SANS_SERIF;
    }

    /** Vendos shkronjat dhe ngjyrat e parazgjedhura për komponentët standardë të Swing-ut. */
    static void install() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException ignored) {
            // mbetet pamja e parazgjedhur
        }
        for (String k : new String[]{"Label", "Button", "TextField", "PasswordField", "TextArea", "ComboBox", "CheckBox",
                "Table", "TableHeader", "List", "Spinner", "OptionPane.message", "OptionPane.button", "TabbedPane",
                "ToolTip", "FormattedTextField", "RadioButton"}) {
            UIManager.put(k + ".font", BODY);
        }
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("ToolTip.background", SIDEBAR);
        UIManager.put("ToolTip.foreground", Color.WHITE);
        UIManager.put("ToolTip.border", BorderFactory.createEmptyBorder(5, 8, 5, 8));
        // rivizaton fushat kur ndryshon fokusi, që korniza blu e fokusit të shfaqet/fshihet menjëherë
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", e -> {
            if (e.getOldValue() instanceof java.awt.Component o) {
                o.repaint();
            }
            if (e.getNewValue() instanceof java.awt.Component n) {
                n.repaint();
            }
        });
    }

    static Border pad(int v, int h) {
        return BorderFactory.createEmptyBorder(v, h, v, h);
    }

    /** Kornizë e rrumbullakosur për fushat; bëhet blu kur fusha ka fokusin. */
    static Border inputBorder() {
        return new FocusBorder();
    }

    private static final class FocusBorder extends javax.swing.border.AbstractBorder {
        @Override
        public void paintBorder(java.awt.Component c, java.awt.Graphics g, int x, int y, int w, int h) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            boolean focus = c.hasFocus();
            g2.setColor(focus ? PRIMARY : new Color(0xCBD5E1));
            g2.setStroke(new java.awt.BasicStroke(focus ? 1.6f : 1f));
            g2.drawRoundRect(x + 1, y + 1, w - 3, h - 3, 10, 10);
            g2.dispose();
        }

        @Override
        public java.awt.Insets getBorderInsets(java.awt.Component c) {
            return new java.awt.Insets(6, 10, 6, 10);
        }
    }

    // ------------------------------------------------------------------ vlerat në shqip

    /** Etiketa dhe ngjyra për një vlerë statusi. */
    record Tag(String label, Color fg, Color bg) {
    }

    private static final Map<String, Tag> TAGS = new HashMap<>();

    private static void tag(Color fg, Color bg, String label, String... values) {
        for (String v : values) {
            TAGS.put(v, new Tag(label, fg, bg));
        }
    }

    static {
        // njësitë
        tag(SUCCESS, SUCCESS_SOFT, "Në raft", "AVAILABLE");
        tag(PRIMARY, PRIMARY_SOFT, "E huazuar", "ON_LOAN");
        tag(WARNING, WARNING_SOFT, "Në mirëmbajtje", "MAINTENANCE");
        tag(MUTED, NEUTRAL_SOFT, "Jashtë përdorimit", "RETIRED");
        tag(SUCCESS, SUCCESS_SOFT, "E re", "NEW");
        tag(SUCCESS, SUCCESS_SOFT, "E mirë", "GOOD");
        tag(WARNING, WARNING_SOFT, "Mesatare", "FAIR");
        tag(DANGER, DANGER_SOFT, "E dëmtuar", "DAMAGED");
        // rezervimet
        tag(PRIMARY, PRIMARY_SOFT, "Aktiv", "ACTIVE");
        tag(SUCCESS, SUCCESS_SOFT, "Në përdorim", "IN_USE");
        tag(MUTED, NEUTRAL_SOFT, "Përfunduar", "COMPLETED");
        tag(MUTED, NEUTRAL_SOFT, "Anuluar", "CANCELLED");
        tag(DANGER, DANGER_SOFT, "Skaduar", "EXPIRED");
        // huazimet / mirëmbajtja / dëmtimet (OPEN ndahet sipas kontekstit, shih tagFor)
        tag(DANGER, DANGER_SOFT, "Me vonesë", "OVERDUE");
        tag(MUTED, NEUTRAL_SOFT, "Kthyer", "RETURNED");
        tag(MUTED, NEUTRAL_SOFT, "Përfunduar", "DONE");
        tag(WARNING, WARNING_SOFT, "Në riparim", "IN_REPAIR");
        tag(SUCCESS, SUCCESS_SOFT, "Zgjidhur", "RESOLVED");
        tag(MUTED, NEUTRAL_SOFT, "E ulët", "LOW");
        tag(WARNING, WARNING_SOFT, "Mesatare", "MEDIUM");
        tag(DANGER, DANGER_SOFT, "E lartë", "HIGH");
        tag(PRIMARY, PRIMARY_SOFT, "Riparim", "REPAIR");
        tag(PRIMARY, PRIMARY_SOFT, "Kalibrim", "CALIBRATION");
        tag(PRIMARY, PRIMARY_SOFT, "Inspektim", "INSPECTION");
        tag(PRIMARY, PRIMARY_SOFT, "Pastrim", "CLEANING");
        tag(SUCCESS, SUCCESS_SOFT, "U riparua", "REPAIRED");
        tag(DANGER, DANGER_SOFT, "E pariparueshme", "UNREPAIRABLE");
        // rolet
        tag(MUTED, NEUTRAL_SOFT, "Përdorues", "USER");
        tag(PRIMARY, PRIMARY_SOFT, "Teknik", "TECHNICIAN");
        tag(WARNING, WARNING_SOFT, "Administrator", "ADMIN");
        tag(SUCCESS, SUCCESS_SOFT, "Po", "true");
        tag(MUTED, NEUTRAL_SOFT, "Jo", "false");
    }

    /** Kthen etiketën me ngjyrë për një vlerë; {@code context} dallon p.sh. OPEN te huazimet nga OPEN te dëmtimet. */
    static Tag tagFor(String value, String context) {
        if (value == null) {
            return null;
        }
        if ("avail".equals(context)) {
            // vlera "x/y": x në raft nga y operative
            String[] p = value.split("/");
            int free = Integer.parseInt(p[0]), total = Integer.parseInt(p[1]);
            if (total == 0) {
                return new Tag("Jo operative", MUTED, NEUTRAL_SOFT);
            }
            return free == 0 ? new Tag("0 nga " + total + " · të zëna", WARNING, WARNING_SOFT)
                    : new Tag(free + " nga " + total + " në raft", SUCCESS, SUCCESS_SOFT);
        }
        if ("OPEN".equals(value)) {
            return switch (context == null ? "" : context) {
                case "loan" -> new Tag("Aktiv", PRIMARY, PRIMARY_SOFT);
                case "damage" -> new Tag("I hapur", DANGER, DANGER_SOFT);
                default -> new Tag("Në proces", WARNING, WARNING_SOFT);
            };
        }
        return TAGS.get(value);
    }

    /** Përkthimi i thjeshtë (vetëm teksti) i një vlere enum. */
    static String label(String value) {
        Tag t = tagFor(value, null);
        return t == null ? value : t.label();
    }
}
