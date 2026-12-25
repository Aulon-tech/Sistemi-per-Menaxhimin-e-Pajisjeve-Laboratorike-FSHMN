package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static fshmn.lab.client.gui.MessageTableModel.date;
import static fshmn.lab.client.gui.MessageTableModel.id;
import static fshmn.lab.client.gui.MessageTableModel.num;
import static fshmn.lab.client.gui.MessageTableModel.strong;
import static fshmn.lab.client.gui.MessageTableModel.tag;
import static fshmn.lab.client.gui.MessageTableModel.text;

/** Administrimi: përdoruesit, statistikat live të serverit (thread-e, lock-e, semaforë) dhe auditimi. */
final class AdminPanel extends JPanel implements MainFrame.Refreshable {
    private final MainFrame f;
    private final MessageTableModel users = new MessageTableModel(
            id("id"), strong("username", "Përdoruesi"), text("fullName", "Emri"), tag("role", "Roli"),
            text("email", "Email"), tag("active", "Aktiv"), date("createdAt", "Krijuar"));
    private final MessageTableModel audit = new MessageTableModel(
            id("id"), date("createdAt", "Koha"), strong("username", "Përdoruesi"), text("action", "Veprimi", 160),
            text("details", "Detajet"));
    private final MessageTableModel permits = new MessageTableModel(
            text("type", "Pajisja"), num("permits", "Leje të lira (= njësi në raft)"));
    private final Gui.Table userTable = Gui.table(users);
    private final Gui.Btn toggleBtn = Gui.secondary("Çaktivizo", this::toggleActive);
    private final JCheckBox live = new JCheckBox("Rifreskim automatik çdo 2 sekonda", true);
    private final AtomicBoolean statsInFlight = new AtomicBoolean();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JPanel tiles = new JPanel(new GridLayout(0, 4, 12, 12));
    private final Map<Long, String> typeNames = new HashMap<>();
    private int section;

    AdminPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);
        body.setOpaque(false);

        // ---- përdoruesit
        JPanel u = new JPanel(new BorderLayout());
        u.setOpaque(false);
        u.add(Gui.scroll(userTable), BorderLayout.CENTER);
        JPanel ua = Gui.row(Gui.primary("+ Përdorues i ri", this::createUser), Box.createHorizontalStrut(8), toggleBtn);
        ((java.awt.FlowLayout) ua.getLayout()).setHgap(0);
        ua.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        u.add(ua, BorderLayout.SOUTH);
        body.add(u, "users");

        // ---- statistikat
        tiles.setOpaque(false);
        live.setOpaque(false);
        live.setFocusPainted(false);
        JPanel s = new JPanel(new BorderLayout(0, 14));
        s.setOpaque(false);
        s.add(tiles, BorderLayout.NORTH);
        JPanel sem = new JPanel(new BorderLayout(0, 8));
        sem.setOpaque(false);
        sem.add(Gui.label("Semaforët sipas pajisjes", Theme.H2, Theme.TEXT), BorderLayout.NORTH);
        sem.add(Gui.scroll(Gui.table(permits, "Asnjë semafor i krijuar ende.")), BorderLayout.CENTER);
        s.add(sem, BorderLayout.CENTER);
        s.add(Gui.row(live), BorderLayout.SOUTH);
        body.add(s, "stats");

        // ---- auditimi
        JPanel a = new JPanel(new BorderLayout());
        a.setOpaque(false);
        a.add(Gui.scroll(Gui.table(audit, "Regjistri i auditimit është bosh.")), BorderLayout.CENTER);
        body.add(a, "audit");

        JPanel tools = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        tools.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        tools.add(Gui.segmented(i -> {
            section = i;
            cards.show(body, new String[]{"users", "stats", "audit"}[i]);
            refresh();
        }, "Përdoruesit", "Serveri live", "Regjistri i auditimit"), BorderLayout.WEST);
        tools.add(Gui.rowRight(Gui.ghost("Rifresko", this::refresh)), BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(false);
        content.add(tools, BorderLayout.NORTH);
        content.add(body, BorderLayout.CENTER);
        add(Gui.page(Gui.pageHeader("Administrimi",
                "Menaxhoni llogaritë, ndiqni ngarkesën e serverit dhe shikoni kush bëri çfarë."), content));

        Gui.onSelect(userTable, this::updateButtons);
        updateButtons();
        // Timer-i i Swing-ut ekzekutohet në EDT; thirrja në rrjet kalon në sfond nëpërmjet f.run(...)
        new Timer(2000, e -> {
            if (live.isSelected() && isShowing() && section == 1) {
                loadStats();
            }
        }).start();
    }

    @Override
    public void refresh() {
        switch (section) {
            case 0 -> loadUsers();
            case 1 -> {
                f.run(null, () -> f.client.callList(Protocol.TYPE_LIST, Message.of("search", "")), rows -> {
                    for (Message m : rows) {
                        typeNames.put(m.getLong("id"), m.getString("name") + " · " + m.getString("lab"));
                    }
                    loadStats();
                });
            }
            default -> loadAudit();
        }
    }

    private void loadUsers() {
        f.run("Po ngarkohen përdoruesit…", () -> f.client.callList(Protocol.USER_LIST, null), rows -> {
            users.setRows(rows);
            updateButtons();
        });
    }

    private void loadAudit() {
        f.run("Po ngarkohet auditimi…", () -> f.client.callList(Protocol.AUDIT_LOG, Message.of("limit", 200)), audit::setRows);
    }

    private void loadStats() {
        if (!statsInFlight.compareAndSet(false, true)) {
            return; // mos grumbullo kërkesa nëse e mëparshmja s'ka mbaruar
        }
        f.run(null, () -> {
            try {
                return f.client.callObject(Protocol.SERVER_STATS, null);
            } finally {
                statsInFlight.set(false);
            }
        }, this::showStats);
    }

    private void showStats(Message m) {
        Message locks = m.getMessage("typeLocks");
        tiles.removeAll();
        Message rmi = m.getMessage("rmi");
        tile("Thirrje RMI tani", rmi.get("activeCalls") + " / " + Gui.num(rmi.get("maxCalls")),
                "maksimumi i arritur: " + Gui.num(rmi.get("peakCalls")), Theme.PRIMARY);
        tile("Thirrje RMI gjithsej", rmi.get("calls"), Gui.num(rmi.get("waitingCalls")) + " në pritje · "
                + Gui.num(rmi.get("rejectedCalls")) + " të refuzuara (BUSY)", Theme.PRIMARY);
        tile("Klientë me njoftime live", rmi.get("subscribers"), Gui.num(rmi.get("eventsSent"))
                + " njoftime të dërguara", Theme.PRIMARY);
        tile("Sesione aktive", m.get("activeSessions"), "përdorues të identifikuar", Theme.TEXT);
        tile("Kërkesa pa sukses", m.get("failedRequests"), "p.sh. pa njësi të lira ose pa leje", Theme.TEXT);
        tile("Lidhje DB të lira", m.get("dbPoolFree") + " / " + Gui.num(m.get("dbPoolMax")), "pool-i i lidhjeve (Semaphore)", Theme.TEXT);
        if (locks != null) {
            tile("Marrje lock-u", locks.get("acquisitions"), Gui.num(locks.get("locks")) + " lock-e sipas llojit", Theme.TEXT);
            long contention = locks.get("contentions") instanceof Number n ? n.longValue() : 0;
            tile("Konkurrime për lock", locks.get("contentions"),
                    Gui.num(locks.get("threadsWaitingNow")) + " thread-e presin tani", contention > 0 ? Theme.WARNING : Theme.TEXT);
        }
        tile("Thread-e JVM", m.get("jvmThreads"), "gjithsej në server", Theme.TEXT);
        tile("Koha e punës", uptime(m.get("uptimeSeconds")), "që nga nisja · porta " + Gui.num(m.get("port")), Theme.TEXT);
        tiles.revalidate();
        tiles.repaint();

        List<Message> rows = new ArrayList<>();
        Message sem = m.getMessage("semaphorePermitsByType");
        if (sem != null) {
            for (Map.Entry<String, Object> e : sem.asMap().entrySet()) {
                Long id = Long.valueOf(e.getKey());
                rows.add(Message.of("type", typeNames.getOrDefault(id, "Lloji #" + id), "permits", e.getValue()));
            }
        }
        permits.setRows(rows);
    }

    private void tile(String caption, Object value, String hint, Color color) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.add(Gui.muted(caption));
        p.add(Box.createVerticalStrut(4));
        p.add(Gui.label(value instanceof Number ? Gui.num(value) : String.valueOf(value),
                Theme.font(java.awt.Font.BOLD, 22), color));
        JLabel h = Gui.label(hint, Theme.font(java.awt.Font.PLAIN, 11), new Color(0x94A3B8));
        p.add(h);
        JComponent card = Gui.card(p);
        card.setBorder(new Gui.RoundBorder(Theme.BORDER, 14, new java.awt.Insets(12, 14, 12, 14)));
        tiles.add(card);
    }

    private static String uptime(Object secs) {
        long s = secs instanceof Number n ? n.longValue() : 0;
        long h = s / 3600, m = (s % 3600) / 60;
        return h > 0 ? h + " orë " + m + " min" : m + " min " + (s % 60) + " s";
    }

    private void updateButtons() {
        Message m = Gui.selected(userTable);
        toggleBtn.setEnabled(m != null && !m.getString("username").equals(f.user.getString("username")));
        toggleBtn.setText(m != null && !m.getBoolean("active", true) ? "Aktivizo" : "Çaktivizo");
    }

    private void createUser() {
        Map<String, String> v = new FormDialog(this, "Përdorues i ri", "Përdoruesi mund ta ndryshojë fjalëkalimin pas hyrjes.")
                .text("username", "Emri i përdoruesit", "", "3–32 karaktere, p.sh. ana.krasniqi")
                .text("fullName", "Emri i plotë", "", null)
                .text("email", "Email (opsional)", "", null)
                .choice("role", "Roli", "USER", new String[]{"USER", "TECHNICIAN", "ADMIN"},
                        new String[]{"Përdorues – student / profesor", "Teknik laboratori", "Administrator"}, null)
                .password("password", "Fjalëkalimi fillestar", "Të paktën 8 karaktere, me shkronja dhe shifra.")
                .require("username", "Shkruani emrin e përdoruesit.")
                .require("fullName", "Shkruani emrin e plotë.")
                .require("password", "Vendosni një fjalëkalim fillestar.")
                .open("Krijo llogarinë");
        if (v == null) {
            return;
        }
        f.run("Po krijohet…", () -> f.client.callObject(Protocol.USER_CREATE, Message.of("username", v.get("username"),
                "fullName", v.get("fullName"), "email", Gui.nullIfBlank(v.get("email")), "role", v.get("role"),
                "password", v.get("password"))), x -> {
            f.info("Llogaria <b>" + x.getString("username") + "</b> u krijua.");
            loadUsers();
        });
    }

    private void toggleActive() {
        Message m = Gui.selected(userTable);
        if (m == null) {
            return;
        }
        boolean nowActive = m.getBoolean("active", true);
        if (nowActive && !f.confirm("Çaktivizo llogarinë?", "<b>" + m.getString("fullName") + "</b> ("
                + m.getString("username") + ") nuk do të mund të hyjë më në sistem.", "Çaktivizo", true)) {
            return;
        }
        f.run("Po ndryshohet…", () -> f.client.callObject(Protocol.USER_SET_ACTIVE,
                Message.of("userId", m.get("id"), "active", !nowActive)), x -> {
            f.info("Llogaria <b>" + m.getString("username") + "</b> u " + (nowActive ? "çaktivizua." : "aktivizua."));
            loadUsers();
        });
    }
}
