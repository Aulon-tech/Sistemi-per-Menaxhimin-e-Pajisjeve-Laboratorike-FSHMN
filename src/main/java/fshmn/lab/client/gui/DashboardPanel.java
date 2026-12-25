package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Ballina: përshëndetje, numrat kryesorë, rezervimet e ardhshme dhe aktiviteti live i laboratorit
 * (njoftime që serveri i dërgon me RMI callback sa herë dikush rezervon, merr ose kthen një pajisje).
 */
final class DashboardPanel extends JPanel implements MainFrame.Refreshable {
    private record Event(LocalDateTime at, String text, String action, boolean mine) {
    }

    private final MainFrame f;
    private final JPanel stats = new JPanel(new GridLayout(1, 4, 14, 0));
    private final JPanel upcoming = new JPanel();
    private final JPanel feed = new JPanel();
    private final List<Event> events = new ArrayList<>();
    private final JLabel liveBadge;

    DashboardPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);

        String name = f.user.getString("fullName");
        String first = name == null ? f.user.getString("username") : name.split("\\s+")[0];
        int h = LocalTime.now().getHour();
        String hello = h < 12 ? "Mirëmëngjes" : h < 18 ? "Mirëdita" : "Mirëmbrëma";
        LocalDate today = LocalDate.now();
        String date = capital(Gui.DAYS[today.getDayOfWeek().getValue() - 1]) + ", " + today.getDayOfMonth() + " "
                + FULL_MONTHS[today.getMonthValue() - 1] + " " + today.getYear();

        stats.setOpaque(false);
        upcoming.setOpaque(false);
        upcoming.setLayout(new BoxLayout(upcoming, BoxLayout.Y_AXIS));
        feed.setOpaque(false);
        feed.setLayout(new BoxLayout(feed, BoxLayout.Y_AXIS));

        liveBadge = Gui.pill(new Theme.Tag("●  LIVE", Theme.SUCCESS, Theme.SUCCESS_SOFT));
        liveBadge.setToolTipText("Njoftimet vijnë menjëherë nga serveri (RMI callback)");

        JPanel cols = new JPanel(new GridLayout(1, 2, 18, 0));
        cols.setOpaque(false);
        cols.add(section("Rezervimet e ardhshme", upcoming,
                Gui.ghost("Shiko të gjitha →", () -> f.select("reservations"))));
        cols.add(section("Aktiviteti në laborator", feed, liveBadge));

        JPanel body = new JPanel(new BorderLayout(0, 18));
        body.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(0, 14));
        top.setOpaque(false);
        top.add(stats, BorderLayout.NORTH);
        top.add(steps(), BorderLayout.SOUTH);
        body.add(top, BorderLayout.NORTH);
        body.add(cols, BorderLayout.CENTER);

        add(Gui.page(Gui.pageHeader(hello + ", " + first, date,
                Gui.secondary("Kthe një pajisje", () -> f.select("loans")),
                Gui.primary("Rezervo një pajisje", () -> f.select("catalog"))), body));
        renderFeed();

        // rifreskon etiketat "para 3 min" çdo 30 sekonda
        new Timer(30_000, e -> renderFeed()).start();
    }

    /** Rrjedha e punës në katër hapa; çdo hap hap faqen përkatëse. */
    private JComponent steps() {
        JPanel row = new JPanel(new GridLayout(1, 4, 8, 0));
        row.setOpaque(false);
        row.add(step(1, "Gjeni pajisjen", "Shihni sa janë në raft", "catalog"));
        row.add(step(2, "Rezervoni", "Zgjidhni ditën dhe orën", "catalog"));
        row.add(step(3, f.staff ? "Dorëzoni" : "Merreni", "Nga 15 min para fillimit", "reservations"));
        row.add(step(4, f.staff ? "Regjistroni kthimin" : "Kthejeni", "Tregoni gjendjen e saj", "loans"));
        return Gui.card(row);
    }

    private JComponent step(int n, String title, String hint, String page) {
        JLabel num = Gui.pill(new Theme.Tag(String.valueOf(n), Theme.PRIMARY, Theme.PRIMARY_SOFT));
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(Gui.label(title, Theme.BODY_BOLD, Theme.TEXT));
        text.add(Gui.muted(hint));
        JPanel left = new JPanel(new java.awt.GridBagLayout());
        left.setOpaque(false);
        left.add(num);
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        p.add(left, BorderLayout.WEST);
        p.add(text, BorderLayout.CENTER);
        p.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        p.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                f.select(page);
            }
        });
        return p;
    }

    private static final String[] FULL_MONTHS = {"janar", "shkurt", "mars", "prill", "maj", "qershor", "korrik",
            "gusht", "shtator", "tetor", "nëntor", "dhjetor"};

    private static String capital(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static JComponent section(String title, JComponent content, JComponent right) {
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        head.add(Gui.label(title, Theme.H2, Theme.TEXT), BorderLayout.WEST);
        head.add(Gui.rowRight(right), BorderLayout.EAST);
        JScrollPane sp = Gui.verticalScroll(content);
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(head, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        return Gui.card(p);
    }

    // ------------------------------------------------------------------ të dhënat

    @Override
    public void refresh() {
        f.run(null, () -> {
            List<Message> res = f.client.callList(f.staff ? Protocol.RESERVATION_ALL : Protocol.RESERVATION_MINE, Message.of("history", false));
            List<Message> loans = f.staff ? f.client.callList(Protocol.LOAN_OPEN, null)
                    : f.client.callList(Protocol.LOAN_MINE, Message.of("history", false));
            List<Message> types = f.client.callList(Protocol.TYPE_LIST, Message.of("search", ""));
            List<Message> damages = f.staff ? f.client.callList(Protocol.DAMAGE_LIST, Message.of("status", "OPEN"))
                    : List.of();
            return new Object[]{res, loans, types, damages};
        }, r -> show(cast(r[0]), cast(r[1]), cast(r[2]), cast(r[3])));
    }

    @SuppressWarnings("unchecked")
    private static List<Message> cast(Object o) {
        return (List<Message>) o;
    }

    private void show(List<Message> res, List<Message> loans, List<Message> types, List<Message> damages) {
        long active = res.stream().filter(m -> "ACTIVE".equals(m.getString("status"))).count();
        long overdue = loans.stream().filter(m -> "OVERDUE".equals(m.getString("status"))).count();
        long onShelf = types.stream().mapToLong(m -> m.get("onShelfUnits") instanceof Number n ? n.longValue() : 0).sum();
        long total = types.stream().mapToLong(m -> m.get("operationalUnits") instanceof Number n ? n.longValue() : 0).sum();

        stats.removeAll();
        stats.add(statCard(Icons.Shape.CALENDAR, "Rezervime aktive", String.valueOf(active),
                active == 0 ? "asnjë në pritje" : "presin të merren", Theme.PRIMARY, Theme.PRIMARY_SOFT));
        stats.add(statCard(Icons.Shape.SWAP, f.staff ? "Huazime të hapura" : "Pajisje në dorë",
                String.valueOf(loans.size()), f.staff ? "në të gjithë laboratorët" : "të huazuara nga ju",
                Theme.SUCCESS, Theme.SUCCESS_SOFT));
        stats.add(f.staff
                ? statCard(Icons.Shape.WRENCH, "Dëmtime të hapura", String.valueOf(damages.size()),
                damages.isEmpty() ? "çdo gjë në rregull" : "presin riparim",
                damages.isEmpty() ? Theme.MUTED : Theme.DANGER, damages.isEmpty() ? Theme.NEUTRAL_SOFT : Theme.DANGER_SOFT)
                : statCard(Icons.Shape.BOLT, "Me vonesë", String.valueOf(overdue),
                overdue == 0 ? "asnjë vonesë" : "kthejini sa më parë",
                overdue == 0 ? Theme.MUTED : Theme.DANGER, overdue == 0 ? Theme.NEUTRAL_SOFT : Theme.DANGER_SOFT));
        stats.add(statCard(Icons.Shape.GRID, "Njësi në raft tani", String.valueOf(onShelf),
                "nga " + total + " operative", Theme.WARNING, Theme.WARNING_SOFT));
        stats.revalidate();
        stats.repaint();

        upcoming.removeAll();
        List<Message> next = new ArrayList<>(res.stream().filter(m -> "ACTIVE".equals(m.getString("status"))).toList());
        next.sort(Comparator.comparing(m -> m.getString("start")));
        if (next.isEmpty()) {
            upcoming.add(empty(f.staff ? "Asnjë rezervim në pritje." : "Nuk keni rezervime të ardhshme.", "Shtypni \"Rezervo një pajisje\" për të filluar."));
        }
        for (Message m : next.subList(0, Math.min(6, next.size()))) {
            upcoming.add(reservationRow(m, f.staff));
        }
        upcoming.revalidate();
        upcoming.repaint();
    }

    private static JComponent statCard(Icons.Shape icon, String caption, String value, String hint, Color fg, Color bg) {
        JLabel ic = new JLabel(Icons.of(icon, 20, fg)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(bg);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        ic.setPreferredSize(new Dimension(40, 40));
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(Gui.muted(caption));
        text.add(Gui.label(value, Theme.font(java.awt.Font.BOLD, 26), Theme.TEXT));
        text.add(Gui.label(hint, Theme.font(java.awt.Font.PLAIN, 11), new Color(0x94A3B8)));
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setOpaque(false);
        JPanel icWrap = new JPanel(new BorderLayout());
        icWrap.setOpaque(false);
        icWrap.add(ic, BorderLayout.NORTH);
        p.add(icWrap, BorderLayout.WEST);
        p.add(text, BorderLayout.CENTER);
        return Gui.card(p);
    }

    private static JComponent reservationRow(Message m, boolean staff) {
        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.add(Gui.label(m.getString("type"), Theme.BODY_BOLD, Theme.TEXT));
        left.add(Gui.muted(Gui.range(m.get("start"), m.get("end"))
                + "   ·   " + (staff ? m.getString("username") : "njësia " + m.getString("inventoryCode"))));
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                BorderFactory.createEmptyBorder(10, 2, 10, 2)));
        row.add(left, BorderLayout.CENTER);
        JPanel pill = new JPanel(new java.awt.GridBagLayout());
        pill.setOpaque(false);
        pill.add(Gui.pill(soonTag(m.getString("start"))));
        row.add(pill, BorderLayout.EAST);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        return row;
    }

    private static Theme.Tag soonTag(String iso) {
        try {
            long min = ChronoUnit.MINUTES.between(LocalDateTime.now(), LocalDateTime.parse(iso));
            if (min <= 15) {
                return new Theme.Tag("Merreni tani", Theme.SUCCESS, Theme.SUCCESS_SOFT);
            }
            if (min < 60 * 24) {
                return new Theme.Tag("Pas " + (min >= 60 ? min / 60 + " orësh" : min + " min"), Theme.PRIMARY,
                        Theme.PRIMARY_SOFT);
            }
            return new Theme.Tag("Pas " + (min / 1440) + (min / 1440 == 1 ? " dite" : " ditësh"), Theme.MUTED,
                    Theme.NEUTRAL_SOFT);
        } catch (RuntimeException e) {
            return new Theme.Tag("Aktiv", Theme.PRIMARY, Theme.PRIMARY_SOFT);
        }
    }

    private static JComponent empty(String title, String hint) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(18, 2, 18, 2));
        p.add(Gui.label(title, Theme.BODY_BOLD, Theme.TEXT));
        p.add(Box.createVerticalStrut(3));
        p.add(Gui.muted(hint));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    // ------------------------------------------------------------------ aktiviteti live

    /** Thirret në EDT kur vjen një njoftim nga serveri (RMI callback). */
    void addEvent(Message e, boolean mine) {
        events.add(0, new Event(LocalDateTime.now(), e.getString("text"), e.getString("action"), mine));
        if (events.size() > 40) {
            events.remove(events.size() - 1);
        }
        renderFeed();
    }

    private void renderFeed() {
        feed.removeAll();
        if (events.isEmpty()) {
            feed.add(empty("Ende asnjë aktivitet.", "Kur dikush rezervon, merr ose kthen një pajisje, shfaqet këtu menjëherë."));
        }
        for (Event e : events) {
            feed.add(eventRow(e));
        }
        feed.revalidate();
        feed.repaint();
    }

    private static JComponent eventRow(Event e) {
        Color dot = switch (e.action() == null ? "" : e.action()) {
            case Protocol.RESERVE, Protocol.LOAN_CHECKOUT, Protocol.LOAN_WALKIN -> Theme.PRIMARY;
            case Protocol.RESERVATION_CANCEL, Protocol.LOAN_RETURN -> Theme.SUCCESS;
            case Protocol.DAMAGE_REPORT, Protocol.UNIT_RETIRE -> Theme.DANGER;
            default -> Theme.WARNING;
        };
        JLabel bullet = new JLabel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(dot);
                g2.fillOval(2, 6, 9, 9);
                g2.dispose();
            }
        };
        bullet.setPreferredSize(new Dimension(18, 20));
        long sec = ChronoUnit.SECONDS.between(e.at(), LocalDateTime.now());
        String ago = sec < 60 ? "tani" : sec < 3600 ? "para " + sec / 60 + " min" : "para " + sec / 3600 + " orësh";
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(Gui.label(e.text() + (e.mine() ? "  (ju)" : ""), Theme.BODY, Theme.TEXT));
        text.add(Gui.label(ago, Theme.font(java.awt.Font.PLAIN, 11), new Color(0x94A3B8)));
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(7, 0, 7, 0));
        JPanel bw = new JPanel(new BorderLayout());
        bw.setOpaque(false);
        bw.add(bullet, BorderLayout.NORTH);
        row.add(bw, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        return row;
    }
}
