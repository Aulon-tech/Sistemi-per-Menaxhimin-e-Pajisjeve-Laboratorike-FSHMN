package fshmn.lab.client.gui;

import fshmn.lab.common.Message;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.AbstractBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

/** Komponentët e përbashkët të ndërfaqes: butona, karta, tabela, kërkim, formatimi i datave. */
final class Gui {
    static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final String[] DAYS = {"e hënë", "e martë", "e mërkurë", "e enjte", "e premte", "e shtunë", "e diel"};
    static final String[] MONTHS = {"jan", "shk", "mar", "pri", "maj", "qer", "korr", "gush", "sht", "tet", "nën", "dhj"};

    private Gui() {
    }

    // ------------------------------------------------------------------ butonat

    enum Kind { PRIMARY, SECONDARY, DANGER, GHOST }

    /** Buton i sheshtë me kënde të rrumbullakosura (vizatohet vetë, s'varet nga pamja e sistemit). */
    static final class Btn extends JButton {
        private final Kind kind;
        private boolean hover;

        Btn(String text, Kind kind, Runnable action) {
            super(text);
            this.kind = kind;
            setFont(Theme.BODY_BOLD);
            setFocusPainted(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
            setForeground(switch (kind) {
                case PRIMARY, DANGER -> Color.WHITE;
                case SECONDARY -> Theme.TEXT;
                case GHOST -> Theme.PRIMARY;
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
            if (action != null) {
                addActionListener(e -> action.run());
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean on = isEnabled();
            Color fill = switch (kind) {
                case PRIMARY -> hover ? Theme.PRIMARY_HOVER : Theme.PRIMARY;
                case DANGER -> hover ? Theme.DANGER.darker() : Theme.DANGER;
                case SECONDARY -> hover ? Theme.NEUTRAL_SOFT : Theme.SURFACE;
                case GHOST -> hover ? Theme.PRIMARY_SOFT : null;
            };
            if (!on && (kind == Kind.PRIMARY || kind == Kind.DANGER)) {
                fill = new Color(0xCBD5E1);
            }
            int w = getWidth(), h = getHeight();
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w - 1, h - 1, 10, 10);
            }
            if (kind == Kind.SECONDARY) {
                g2.setColor(Theme.BORDER.darker());
                g2.drawRoundRect(0, 0, w - 1, h - 1, 10, 10);
            }
            g2.dispose();
            setForeground(on ? switch (kind) {
                case PRIMARY, DANGER -> Color.WHITE;
                case SECONDARY -> Theme.TEXT;
                case GHOST -> Theme.PRIMARY;
            } : (kind == Kind.PRIMARY || kind == Kind.DANGER ? Color.WHITE : new Color(0xA0AEC0)));
            super.paintComponent(g);
        }
    }

    static Btn primary(String text, Runnable action) {
        return new Btn(text, Kind.PRIMARY, action);
    }

    static Btn secondary(String text, Runnable action) {
        return new Btn(text, Kind.SECONDARY, action);
    }

    static Btn danger(String text, Runnable action) {
        return new Btn(text, Kind.DANGER, action);
    }

    static Btn ghost(String text, Runnable action) {
        return new Btn(text, Kind.GHOST, action);
    }

    /** Mbështetje për kodin e vjetër. */
    static JButton button(String text, Runnable action) {
        return secondary(text, action);
    }

    // ------------------------------------------------------------------ paraqitja

    /** Kornizë me kënde të rrumbullakosura. */
    static final class RoundBorder extends AbstractBorder {
        private final Color color;
        private final int radius;
        private final Insets pad;

        RoundBorder(Color color, int radius, Insets pad) {
            this.color = color;
            this.radius = radius;
            this.pad = pad;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(x, y, w - 1, h - 1, radius, radius);
            g2.dispose();
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(pad.top, pad.left, pad.bottom, pad.right);
        }
    }

    /** Panel i bardhë (kartë) me kornizë të butë. */
    static JPanel card(JComponent body) {
        JPanel p = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.SURFACE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(new RoundBorder(Theme.BORDER, 14, new Insets(14, 16, 14, 16)));
        p.add(body, BorderLayout.CENTER);
        return p;
    }

    /** Rresht horizontal komponentësh (pa sfond). */
    static JPanel row(Component... comps) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        p.setOpaque(false);
        for (Component c : comps) {
            p.add(c);
        }
        return p;
    }

    static JPanel rowRight(Component... comps) {
        JPanel p = row(comps);
        ((FlowLayout) p.getLayout()).setAlignment(FlowLayout.RIGHT);
        return p;
    }

    /** Mbështetje për kodin e vjetër. */
    static JPanel bar(Component... comps) {
        return row(comps);
    }

    static JLabel label(String text, java.awt.Font font, Color color) {
        JLabel l = new JLabel(text) {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(d.width + 4, d.height); // rezervë, që shkronja e fundit të mos pritet
            }

            @Override
            public Dimension getMaximumSize() {
                return isMaximumSizeSet() ? super.getMaximumSize() : getPreferredSize();
            }
        };
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    static JLabel muted(String text) {
        return label(text, Theme.SMALL, Theme.MUTED);
    }

    /** Koka e faqes: titulli, një fjali që shpjegon çfarë bëhet këtu dhe veprimet kryesore djathtas. */
    static JComponent pageHeader(String title, String subtitle, Component... actions) {
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(label(title, Theme.H1, Theme.TEXT));
        text.add(Box.createVerticalStrut(3));
        text.add(label(subtitle, Theme.BODY, Theme.MUTED));
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(0, 0, 14, 0));
        p.add(text, BorderLayout.WEST);
        JPanel right = rowRight(actions);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    /** Faqe standarde: koka sipër, përmbajtja poshtë, me hapësirë anash. */
    static JPanel page(JComponent header, JComponent content) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(Theme.BG);
        p.setBorder(BorderFactory.createEmptyBorder(22, 26, 18, 26));
        p.add(header, BorderLayout.NORTH);
        p.add(content, BorderLayout.CENTER);
        return p;
    }

    /** Përmbajtje që lëviz vetëm vertikalisht: gjerësia ndjek dritaren, ndaj nuk del shirit horizontal. */
    static JScrollPane verticalScroll(JComponent content) {
        final class Fit extends JPanel implements javax.swing.Scrollable {
            Fit() {
                super(new BorderLayout());
                setOpaque(false);
                add(content, BorderLayout.NORTH);
            }

            @Override
            public Dimension getPreferredScrollableViewportSize() {
                return getPreferredSize();
            }

            @Override
            public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) {
                return 16;
            }

            @Override
            public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) {
                return 120;
            }

            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }

            @Override
            public boolean getScrollableTracksViewportHeight() {
                return false;
            }
        }
        JScrollPane sp = new JScrollPane(new Fit(), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        return sp;
    }

    /** Pllakë me një numër të madh (p.sh. "2 në raft"). */
    static JComponent stat(String caption, String value, Color color) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JLabel v = label(value, Theme.font(java.awt.Font.BOLD, 22), color);
        p.add(v);
        p.add(muted(caption));
        p.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 22));
        return p;
    }

    /** Etiketë-flluskë me ngjyrë (p.sh. statusi). */
    static JLabel pill(Theme.Tag tag) {
        JLabel l = new JLabel(tag.label()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(tag.bg());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        l.setFont(Theme.font(java.awt.Font.BOLD, 12));
        l.setForeground(tag.fg());
        l.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        return l;
    }

    /** Ndërprerës me disa opsione (p.sh. "Aktive / Të gjitha"); thërret onChange me indeksin e zgjedhur. */
    static JComponent segmented(java.util.function.IntConsumer onChange, String... labels) {
        return segmented(0, onChange, labels);
    }

    static JComponent segmented(int initial, java.util.function.IntConsumer onChange, String... labels) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.NEUTRAL_SOFT);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        JLabel[] items = new JLabel[labels.length];
        int[] sel = {initial};
        Runnable paint = () -> {
            for (int i = 0; i < items.length; i++) {
                items[i].setForeground(i == sel[0] ? Theme.TEXT : Theme.MUTED);
                items[i].putClientProperty("sel", i == sel[0]);
                items[i].repaint();
            }
        };
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            JLabel l = new JLabel(labels[i]) {
                @Override
                protected void paintComponent(Graphics g) {
                    if (Boolean.TRUE.equals(getClientProperty("sel"))) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(Theme.SURFACE);
                        g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 9, 9);
                        g2.dispose();
                    }
                    super.paintComponent(g);
                }
            };
            l.setFont(Theme.BODY_BOLD);
            l.setBorder(BorderFactory.createEmptyBorder(6, 14, 6, 14));
            l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            l.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (sel[0] != idx) {
                        sel[0] = idx;
                        paint.run();
                        onChange.accept(idx);
                    }
                }
            });
            items[i] = l;
            p.add(l);
        }
        paint.run();
        return p;
    }

    // ------------------------------------------------------------------ fushat

    /** Fushë teksti me tekst ndihmës (placeholder) kur është bosh. */
    static final class HintField extends JTextField {
        private final String hint;

        HintField(String hint, int cols) {
            super(cols);
            this.hint = hint;
            setBorder(Theme.inputBorder());
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && hint != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(new Color(0x94A3B8));
                g2.setFont(getFont());
                Insets in = getInsets();
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(hint, in.left, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        }
    }

    /** Fushë kërkimi që filtron ndërsa shkruani (me vonesë të vogël, pa e rënduar serverin). */
    static HintField searchField(String hint, Consumer<String> onChange) {
        HintField f = new HintField(hint, 22);
        Timer debounce = new Timer(250, e -> onChange.accept(f.getText().trim()));
        debounce.setRepeats(false);
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                debounce.restart();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                debounce.restart();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                debounce.restart();
            }
        });
        return f;
    }

    // ------------------------------------------------------------------ tabelat

    /** Tabelë me rreshta të alternuar, statuse me ngjyra dhe mesazh kur është bosh. */
    static final class Table extends JTable {
        private String emptyText;

        Table(MessageTableModel model, String emptyText) {
            super(model);
            this.emptyText = emptyText;
        }

        void setEmptyText(String text) {
            this.emptyText = text;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() == 0 && emptyText != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(Theme.BODY);
                g2.setColor(Theme.MUTED);
                FontMetrics fm = g2.getFontMetrics();
                int y = 48;
                for (String line : emptyText.split("\n")) {
                    g2.drawString(line, (getWidth() - fm.stringWidth(line)) / 2, y);
                    y += fm.getHeight() + 2;
                }
                g2.dispose();
            }
        }
    }

    static Table table(MessageTableModel model) {
        return table(model, "Nuk ka të dhëna për t'u shfaqur.");
    }

    static Table table(MessageTableModel model, String emptyText) {
        Table t = new Table(model, emptyText);
        t.setAutoCreateRowSorter(true);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setRowHeight(34);
        t.setFillsViewportHeight(true);
        t.setShowGrid(false);
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setBackground(Theme.SURFACE);
        t.setSelectionBackground(Theme.ROW_SELECTED);
        t.setSelectionForeground(Theme.TEXT);
        t.setFont(Theme.BODY);
        t.setDefaultRenderer(Object.class, new CellRenderer(model));
        t.setDefaultRenderer(Double.class, new CellRenderer(model));
        t.setDefaultRenderer(LocalDateTime.class, new CellRenderer(model));
        JTableHeader h = t.getTableHeader();
        h.setReorderingAllowed(false);
        h.setDefaultRenderer(new HeaderRenderer());
        h.setPreferredSize(new Dimension(10, 34));
        applyWidths(t);
        t.addPropertyChangeListener("model", e -> {
            if (t.getModel() instanceof MessageTableModel m) {
                CellRenderer r = new CellRenderer(m);
                t.setDefaultRenderer(Object.class, r);
                t.setDefaultRenderer(Double.class, r);
                t.setDefaultRenderer(LocalDateTime.class, r);
                applyWidths(t);
            }
        });
        return t;
    }

    private static void applyWidths(JTable t) {
        MessageTableModel m = (MessageTableModel) t.getModel();
        for (int i = 0; i < m.getColumnCount() && i < t.getColumnModel().getColumnCount(); i++) {
            int w = m.column(i).width();
            if (w > 0) {
                TableColumn c = t.getColumnModel().getColumn(i);
                c.setPreferredWidth(w);
                if (w <= 70) {
                    c.setMaxWidth(w + 20);
                }
            }
        }
    }

    static JScrollPane scroll(JComponent c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(new RoundBorder(Theme.BORDER, 12, new Insets(1, 1, 1, 1)));
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setBackground(Theme.SURFACE);
        return sp;
    }

    private static final class HeaderRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, false, false, r, c);
            setFont(Theme.font(java.awt.Font.BOLD, 12));
            setForeground(Theme.MUTED);
            setBackground(new Color(0xF8FAFC));
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER), BorderFactory.createEmptyBorder(0, 10, 0, 10)));
            setText(v == null ? "" : v.toString());
            setToolTipText(getText());
            Object first = t.getRowCount() == 0 ? null : t.getValueAt(0, c);
            boolean id = ((MessageTableModel) t.getModel()).column(t.convertColumnIndexToModel(c)).kind()
                    == MessageTableModel.Kind.ID;
            setHorizontalAlignment(first instanceof Number && !id ? SwingConstants.RIGHT : SwingConstants.LEFT);
            return this;
        }
    }

    /** Vizaton qelizat sipas llojit të kolonës: tekst, datë, numër ose status me ngjyrë. */
    private static final class CellRenderer extends DefaultTableCellRenderer {
        private final MessageTableModel model;
        private Theme.Tag tag;

        CellRenderer(MessageTableModel model) {
            this.model = model;
            putClientProperty("html.disable", Boolean.TRUE); // teksti i përdoruesve nuk interpretohet si HTML
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            MessageTableModel.Col col = model.column(t.convertColumnIndexToModel(c));
            tag = null;
            setFont(Theme.BODY);
            setForeground(Theme.TEXT);
            setHorizontalAlignment(SwingConstants.LEFT);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            setBackground(sel ? Theme.ROW_SELECTED : (r % 2 == 1 ? Theme.ROW_ALT : Theme.SURFACE));
            setToolTipText(null);
            switch (col.kind()) {
                case TAG -> {
                    tag = v == null ? null : Theme.tagFor(v.toString(), col.context());
                    setText(tag == null ? (v == null ? "–" : v.toString()) : "");
                }
                case DATE -> setText(v instanceof LocalDateTime d ? when(d) : "–");
                case NUM -> {
                    setHorizontalAlignment(SwingConstants.RIGHT);
                    setText(num(v));
                }
                case ID -> {
                    setForeground(Theme.MUTED);
                    setText(v == null ? "" : "#" + num(v));
                }
                case STRONG -> {
                    setFont(Theme.BODY_BOLD);
                    setText(v == null ? "–" : v.toString());
                }
                default -> {
                    if (v instanceof Number) {
                        setHorizontalAlignment(SwingConstants.RIGHT);
                    }
                    String s = v == null ? "–" : (v instanceof Number ? num(v) : v.toString());
                    setText(s);
                    if (s.length() > 30) {
                        setToolTipText(s);
                    }
                }
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (tag != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(Theme.font(java.awt.Font.BOLD, 12));
                FontMetrics fm = g2.getFontMetrics();
                int w = fm.stringWidth(tag.label()) + 18, h = 22;
                int y = (getHeight() - h) / 2;
                g2.setColor(tag.bg());
                g2.fillRoundRect(10, y, w, h, h, h);
                g2.setColor(tag.fg());
                g2.drawString(tag.label(), 19, y + (h + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        }
    }

    static String num(Object v) {
        if (v == null) {
            return "–";
        }
        if (v instanceof Number n) {
            double d = n.doubleValue();
            return d == Math.rint(d) ? String.valueOf((long) d) : String.format(java.util.Locale.ROOT, "%.1f", d);
        }
        return v.toString();
    }

    static Message selected(JTable t) {
        int view = t.getSelectedRow();
        if (view < 0) {
            return null;
        }
        return ((MessageTableModel) t.getModel()).rowAt(t.convertRowIndexToModel(view));
    }

    static void onSelect(JTable t, Runnable r) {
        t.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                r.run();
            }
        });
    }

    static void onDoubleClick(JTable t, Runnable r) {
        t.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && t.getSelectedRow() >= 0) {
                    r.run();
                }
            }
        });
    }

    /** Dialog i thjeshtë që shfaq një tabelë (p.sh. orari, historiku). */
    static void showTable(Component parent, String title, String subtitle, JComponent content) {
        Window w = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(w, title, JDialog.ModalityType.APPLICATION_MODAL);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.SURFACE);
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.add(label(title, Theme.H2, Theme.TEXT));
        if (subtitle != null) {
            head.add(Box.createVerticalStrut(3));
            head.add(muted(subtitle));
        }
        root.add(head, BorderLayout.NORTH);
        root.add(content, BorderLayout.CENTER);
        root.add(rowRight(primary("Mbyll", d::dispose)), BorderLayout.SOUTH);
        d.setContentPane(root);
        content.setPreferredSize(new Dimension(880, Math.max(400, content.getPreferredSize().height)));
        d.pack();
        d.setSize(920, Math.min(740, d.getHeight()));
        d.setLocationRelativeTo(w);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), javax.swing.KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.setVisible(true);
    }

    static JScrollPane tableOf(java.util.List<Message> rows, String empty, MessageTableModel.Col... cols) {
        MessageTableModel m = new MessageTableModel(cols);
        m.setRows(rows);
        return scroll(table(m, empty));
    }

    // ------------------------------------------------------------------ datat

    /** Datë e lexueshme: "sot 10:00", "nesër 14:30", "e hënë 7 dhj, 09:00" ose "07.12.2026 09:00". */
    static String when(LocalDateTime d) {
        if (d == null) {
            return "–";
        }
        LocalDate today = LocalDate.now();
        LocalDate day = d.toLocalDate();
        String hm = d.format(HM);
        if (day.equals(today)) {
            return "sot, " + hm;
        }
        if (day.equals(today.plusDays(1))) {
            return "nesër, " + hm;
        }
        if (day.equals(today.minusDays(1))) {
            return "dje, " + hm;
        }
        if (Math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, day)) < 7) {
            return dayName(day) + ", " + hm;
        }
        return d.format(DM) + " " + hm;
    }

    /** Interval i shkurtër: "nesër, 10:00 – 13:00", ose me të dy datat kur mbaron ditë tjetër. */
    static String range(Object startIso, Object endIso) {
        try {
            LocalDateTime s = LocalDateTime.parse(String.valueOf(startIso));
            LocalDateTime e = LocalDateTime.parse(String.valueOf(endIso));
            return when(s) + " – " + (s.toLocalDate().equals(e.toLocalDate()) ? e.format(HM) : when(e));
        } catch (java.time.format.DateTimeParseException ex) {
            return "–";
        }
    }

    static String whenIso(Object iso) {
        if (iso == null) {
            return "–";
        }
        try {
            return when(LocalDateTime.parse(iso.toString()));
        } catch (java.time.format.DateTimeParseException e) {
            return iso.toString();
        }
    }

    static String dayName(LocalDate d) {
        return DAYS[d.getDayOfWeek().getValue() - 1] + " " + d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1];
    }

    /** Ditë e shkurtër për kokën e orarit, p.sh. "hën 7 dhj". */
    static String dayShort(LocalDate d) {
        String[] names = {"hën", "mar", "mër", "enj", "pre", "sht", "die"};
        return names[d.getDayOfWeek().getValue() - 1] + " " + d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1];
    }

    static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
