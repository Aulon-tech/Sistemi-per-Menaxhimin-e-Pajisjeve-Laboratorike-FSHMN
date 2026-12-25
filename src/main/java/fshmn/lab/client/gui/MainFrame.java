package fshmn.lab.client.gui;

import fshmn.lab.client.LabApi;
import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Dritarja kryesore e klientit grafik: menu anësore (sipas rolit) + faqja aktive + shiriti i statusit.
 *
 * <p><b>Rregulli i artë i Swing-ut:</b> komponentët grafikë preken vetëm nga Event Dispatch Thread (EDT).
 * Thirrjet në rrjet bëhen me {@link SwingWorker} në një thread sfondi (metoda {@link #run}); rezultati
 * kthehet në EDT te {@code done()}. Kështu dritarja nuk "ngrin" kurrë gjatë pritjes për serverin.</p>
 */
final class MainFrame extends JFrame {

    /** Interface për faqet që rifreskohen kur hapen. */
    interface Refreshable {
        void refresh();
    }

    @FunctionalInterface
    interface Work<T> {
        T call() throws Exception;
    }

    final LabApi client;
    final Message user;
    final boolean staff;
    final boolean admin;
    private final JLabel status = Gui.label(" ", Theme.SMALL, Theme.MUTED);
    private final AtomicInteger busy = new AtomicInteger();
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final List<NavItem> nav = new ArrayList<>();
    private final Map<String, JComponent> pages = new java.util.HashMap<>();
    private final DashboardPanel dashboard;
    private volatile String currentPage = "home";
    private final String host;
    private final int port;
    private final JLabel connection = Gui.label(" ", Theme.SMALL, Theme.SUCCESS);
    private final java.util.concurrent.atomic.AtomicBoolean checking = new java.util.concurrent.atomic.AtomicBoolean();
    private Timer heartbeat;
    private boolean leaving;
    private Timer liveRefresh;
    private JPanel toast;
    private Timer toastTimer;

    MainFrame(LabApi client, Message user, String host, int port) {
        super("FSHMN – Pajisjet Laboratorike");
        this.client = client;
        this.user = user;
        this.host = host;
        this.port = port;
        String role = user.getString("role");
        this.admin = "ADMIN".equals(role);
        this.staff = admin || "TECHNICIAN".equals(role);

        // ---- menuja anësore
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Theme.SIDEBAR);
        side.setPreferredSize(new Dimension(252, 10));

        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.Y_AXIS));
        brand.setBorder(BorderFactory.createEmptyBorder(22, 20, 22, 20));
        brand.add(Gui.label("FSHMN Lab", Theme.font(java.awt.Font.BOLD, 19), Color.WHITE));
        brand.add(Box.createVerticalStrut(2));
        brand.add(Gui.label("Pajisjet laboratorike", Theme.SMALL, new Color(0x94A3B8)));
        side.add(brand, BorderLayout.NORTH);

        JPanel menu = new JPanel();
        menu.setOpaque(false);
        menu.setLayout(new BoxLayout(menu, BoxLayout.Y_AXIS));
        menu.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        side.add(menu, BorderLayout.CENTER);

        dashboard = new DashboardPanel(this);
        addPage(menu, "home", Icons.Shape.HOME, "Ballina", "Përmbledhja e ditës", dashboard);
        addPage(menu, "catalog", Icons.Shape.GRID, "Katalogu", "Gjeni dhe rezervoni pajisje", new CatalogPanel(this));
        addPage(menu, "reservations", Icons.Shape.CALENDAR, staff ? "Rezervimet" : "Rezervimet e mia", staff ? "Dorëzoni ose anuloni" : "Merrni ose anuloni", new ReservationsPanel(this));
        addPage(menu, "loans", Icons.Shape.SWAP, staff ? "Huazimet" : "Huazimet e mia", "Kthimi i pajisjeve", new LoansPanel(this));
        if (staff) {
            menu.add(section("STAFI"));
            addPage(menu, "maintenance", Icons.Shape.WRENCH, "Mirëmbajtja", "Dëmtime dhe riparime", new MaintenancePanel(this));
            addPage(menu, "reports", Icons.Shape.CHART, "Raportet", "Përdorimi dhe inventari", new ReportsPanel(this));
        }
        if (admin) {
            addPage(menu, "admin", Icons.Shape.SHIELD, "Administrimi", "Përdoruesit dhe serveri", new AdminPanel(this));
        }
        side.add(userCard(role), BorderLayout.SOUTH);

        // ---- shiriti i statusit
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(Theme.SURFACE);
        statusBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER), Theme.pad(5, 16)));
        statusBar.add(status, BorderLayout.WEST);
        statusBar.add(Gui.rowRight(connection), BorderLayout.EAST);
        showConnected(true);

        JPanel main = new JPanel(new BorderLayout());
        main.add(content, BorderLayout.CENTER);
        main.add(statusBar, BorderLayout.SOUTH);

        setLayout(new BorderLayout());
        add(side, BorderLayout.WEST);
        add(main, BorderLayout.CENTER);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
        setMinimumSize(new Dimension(1100, 680));
        setSize(1280, 800);
        setLocationRelativeTo(null);
        select("home");
        startLiveEvents();

        // Kontrollon çdo 10 sekonda nëse serveri përgjigjet dhe e tregon poshtë djathtas
        heartbeat = new Timer(10_000, e -> checkConnection());
        heartbeat.start();
    }

    // ------------------------------------------------------------------ navigimi

    private void addPage(JPanel menu, String id, Icons.Shape icon, String title, String hint, JComponent page) {
        NavItem item = new NavItem(id, icon, title, hint);
        nav.add(item);
        menu.add(item);
        menu.add(Box.createVerticalStrut(2));
        content.add(page, id);
        pages.put(id, page);
    }

    private static JComponent section(String text) {
        JLabel l = Gui.label(text, Theme.font(java.awt.Font.BOLD, 11), new Color(0x64748B));
        l.setBorder(BorderFactory.createEmptyBorder(16, 12, 6, 0));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        return l;
    }

    void select(String id) {
        currentPage = id;
        for (NavItem n : nav) {
            n.setSelected(n.id.equals(id));
        }
        cards.show(content, id);
        if (pages.get(id) instanceof Refreshable r) {
            r.refresh();
        }
    }

    /** Një element i menysë anësore: titulli + një fjalë ndihmëse; i zgjedhuri theksohet me ngjyrë. */
    private final class NavItem extends JPanel {
        final String id;
        private boolean selected;
        private boolean hover;
        private final JLabel title;
        private final JLabel hint;

        private final JLabel iconLabel;
        private final javax.swing.Icon iconOn;
        private final javax.swing.Icon iconOff;

        NavItem(String id, Icons.Shape shape, String titleText, String hintText) {
            this.id = id;
            setOpaque(false);
            setLayout(new BorderLayout(12, 0));
            setBorder(BorderFactory.createEmptyBorder(9, 12, 9, 10));
            iconOn = Icons.of(shape, 20, Color.WHITE);
            iconOff = Icons.of(shape, 20, new Color(0x94A3B8));
            iconLabel = new JLabel(iconOff);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            title = Gui.label(titleText, Theme.BODY_BOLD, Theme.SIDEBAR_TEXT);
            hint = Gui.label(hintText, Theme.SMALL, new Color(0x64748B));
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            text.add(title);
            text.add(Box.createVerticalStrut(1));
            text.add(hint);
            add(iconLabel, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    select(NavItem.this.id);
                }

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
        }

        void setSelected(boolean s) {
            selected = s;
            title.setForeground(s ? Color.WHITE : Theme.SIDEBAR_TEXT);
            iconLabel.setIcon(s ? iconOn : iconOff);
            hint.setForeground(s ? new Color(0xBFD3FE) : new Color(0x64748B));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (selected || hover) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(selected ? Theme.PRIMARY : Theme.SIDEBAR_HOVER);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    private JComponent userCard(String role) {
        String name = user.getString("fullName");
        String initials = initials(name == null ? user.getString("username") : name);
        JLabel avatar = new JLabel(initials, JLabel.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.PRIMARY);
                g2.fillOval(0, 0, getWidth() - 1, getHeight() - 1);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        avatar.setForeground(Color.WHITE);
        avatar.setFont(Theme.BODY_BOLD);
        avatar.setPreferredSize(new Dimension(38, 38));

        JPanel who = new JPanel();
        who.setOpaque(false);
        who.setLayout(new BoxLayout(who, BoxLayout.Y_AXIS));
        JLabel nameLabel = Gui.label(name, Theme.BODY_BOLD, Color.WHITE);
        nameLabel.setToolTipText(name);
        who.add(nameLabel);
        who.add(Gui.label(roleLabel(role) + " · " + user.getString("username"), Theme.SMALL, new Color(0x94A3B8)));

        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        top.add(avatar, BorderLayout.WEST);
        top.add(who, BorderLayout.CENTER);

        JPanel links = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        links.setOpaque(false);
        links.add(link("Fjalëkalimi", this::changePassword));
        links.add(Box.createHorizontalStrut(14));
        links.add(link("Dil", this::signOut));

        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0x1E293B)), Theme.pad(16, 20)));
        p.add(top, BorderLayout.NORTH);
        p.add(links, BorderLayout.SOUTH);
        return p;
    }

    private static JLabel link(String text, Runnable action) {
        JLabel l = Gui.label(text, Theme.SMALL, new Color(0x93C5FD));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                action.run();
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                l.setForeground(Color.WHITE);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                l.setForeground(new Color(0x93C5FD));
            }
        });
        return l;
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && sb.length() < 2) {
                sb.append(Character.toUpperCase(part.charAt(0)));
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ njoftimet live (RMI callback)

    /**
     * Abonohet te serveri për njoftime live. Serveri thërret callback-un në një thread të RMI-së; ne e kalojmë
     * punën në EDT me invokeLater, sepse komponentët Swing nuk janë thread-safe.
     */
    private void startLiveEvents() {
        liveRefresh = new Timer(700, e -> {
            if (pages.get(currentPage) instanceof Refreshable r
                    && ("home".equals(currentPage) || "catalog".equals(currentPage)
                    || staff && ("reservations".equals(currentPage) || "loans".equals(currentPage)))) {
                r.refresh();
            }
        });
        liveRefresh.setRepeats(false);
        run(null, () -> {
            client.addEventListener(e -> javax.swing.SwingUtilities.invokeLater(() -> onLiveEvent(e)));
            return Boolean.TRUE;
        }, ok -> {
        });
    }

    private void showConnected(boolean ok) {
        connection.setForeground(ok ? Theme.SUCCESS : Theme.DANGER);
        connection.setText(ok ? "●  Lidhur me serverin " + host + ":" + port + " (Java RMI)"
                : "●  Pa lidhje me serverin – po riprovohet…");
    }

    private void checkConnection() {
        if (!checking.compareAndSet(false, true)) {
            return; // kontrolli i mëparshëm ende pret
        }
        new SwingWorker<Boolean, Void>() {
            private boolean restarted;

            @Override
            protected Boolean doInBackground() {
                try {
                    client.call(Protocol.PING, null);
                    return true;
                } catch (LabException e) {
                    return true; // serveri u përgjigj, edhe pse i zënë
                } catch (java.rmi.NoSuchObjectException e) {
                    restarted = true; // serveri u rinis: stub-i dhe sesioni i vjetër nuk vlejnë më
                    return false;
                } catch (IOException e) {
                    return false;
                }
            }

            @Override
            protected void done() {
                checking.set(false);
                try {
                    showConnected(get());
                } catch (InterruptedException | ExecutionException e) {
                    showConnected(false);
                }
                if (restarted) {
                    backToLogin("Serveri u rinis", "Lidhuni përsëri me llogarinë tuaj për të vazhduar.");
                }
            }
        }.execute();
    }

    /** Mbyll dritaren dhe kthehet te hyrja (dalje, sesion i skaduar ose server i rinisur). */
    private void backToLogin(String title, String message) {
        if (leaving) {
            return;
        }
        leaving = true;
        heartbeat.stop();
        if (title != null) {
            alert(title, message, warnTag());
        }
        Thread t = new Thread(this::disconnect, "gui-logout");
        t.setDaemon(true);
        t.start();
        LabGuiClient.showLogin(host, port);
        dispose();
    }

    private void disconnect() {
        try {
            client.logout();
        } catch (IOException | RuntimeException ignored) {
            // sesioni mbyllet gjithsesi vetë pas 30 minutash
        }
        client.close();
    }

    private void onLiveEvent(Message e) {
        boolean mine = user.getString("username").equals(e.getString("actor"));
        dashboard.addEvent(e, mine);
        if (!mine) {
            toast("<span style='color:#2563EB'><b>LIVE</b></span>&nbsp; " + e.getString("text"), Theme.PRIMARY, 4500);
        }
        liveRefresh.restart(); // rifreskon faqen aktuale (një herë, edhe nëse vijnë shumë njoftime njëherësh)
    }

    // ------------------------------------------------------------------ puna në sfond

    /** Ekzekuton punën në sfond (SwingWorker) dhe thërret onSuccess në EDT. */
    <T> void run(String busyText, Work<T> work, Consumer<T> onSuccess) {
        if (busyText != null) {
            setBusy(1, busyText);
        }
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                if (busyText != null) {
                    setBusy(-1, null);
                }
                try {
                    T result = get();
                    if (onSuccess != null) {
                        onSuccess.accept(result);
                    }
                } catch (ExecutionException ex) {
                    showError(ex.getCause());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void setBusy(int delta, String text) {
        int n = busy.addAndGet(delta);
        if (n > 0) {
            if (text != null) {
                status.setText(text);
            }
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        } else {
            status.setText(" ");
            setCursor(Cursor.getDefaultCursor());
        }
    }

    // ------------------------------------------------------------------ njoftimet

    void showError(Throwable t) {
        if (leaving) {
            return;
        }
        if (t instanceof LabException le) {
            switch (le.code()) {
                case NOT_AVAILABLE -> alert("Nuk ka njësi të lira", le.getMessage()
                        + "<br><br>Provoni një orar tjetër ose shikoni <b>Orarin</b> e pajisjes.", warnTag());
                case UNAUTHORIZED -> backToLogin("Sesioni ka skaduar",
                        "Për siguri, sesioni mbyllet pas 30 minutash pa aktivitet.<br>Hyni përsëri për të vazhduar.");
                case FORBIDDEN -> alert("Nuk keni leje", le.getMessage(), errTag());
                case CONFLICT -> alert("Veprimi nuk u krye", le.getMessage(), warnTag());
                case BUSY -> alert("Serveri është i zënë", le.getMessage() + "<br>Provoni përsëri pas pak.", warnTag());
                default -> alert(le.code() == ErrorCode.BAD_REQUEST ? "Kontrolloni të dhënat" : "Ndodhi një gabim",
                        le.getMessage(), errTag());
            }
        } else if (t instanceof java.rmi.NoSuchObjectException) {
            checkConnection();
        } else if (t instanceof IOException) {
            showConnected(false);
            alert("Lidhja me serverin u ndërpre", "Kontrolloni që serveri të jetë ndezur, pastaj provoni përsëri.", errTag());
        } else {
            alert("Ndodhi një gabim", String.valueOf(t), errTag());
        }
    }

    private static Theme.Tag warnTag() {
        return new Theme.Tag("", Theme.WARNING, Theme.WARNING_SOFT);
    }

    private static Theme.Tag errTag() {
        return new Theme.Tag("", Theme.DANGER, Theme.DANGER_SOFT);
    }

    /** Dialog njoftimi me ngjyrë sipas llojit (paralajmërim / gabim). */
    void alert(String title, String htmlMessage, Theme.Tag style) {
        FormDialog d = new FormDialog(this, title, null);
        d.note(htmlMessage, style);
        d.openInfo("Në rregull");
    }

    /** Njoftim i shkurtër jo-bllokues në këndin poshtë djathtas; zhduket vetë pas pak sekondash. */
    void toast(String html, boolean success) {
        toast(html, success ? Theme.SUCCESS : Theme.WARNING, success ? 5000 : 6000);
    }

    void toast(String html, Color fg, int millis) {
        JLayeredPane lp = getLayeredPane();
        if (toast != null) {
            lp.remove(toast);
            toastTimer.stop();
        }
        JLabel text = new JLabel("<html><div style='width:300px'>" + html + "</div></html>");
        text.setFont(Theme.BODY);
        text.setForeground(Theme.TEXT);
        JLabel icon = Gui.label(fg.equals(Theme.WARNING) ? "!" : "●", Theme.font(java.awt.Font.BOLD, 16), fg);
        icon.setVerticalAlignment(JLabel.TOP);
        JPanel p = new JPanel(new BorderLayout(12, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0, 0, 0, 25));
                g2.fillRoundRect(2, 3, getWidth() - 3, getHeight() - 3, 14, 14);
                g2.setColor(Theme.SURFACE);
                g2.fillRoundRect(0, 0, getWidth() - 3, getHeight() - 4, 14, 14);
                g2.setColor(fg);
                g2.fillRoundRect(0, 0, 5, getHeight() - 4, 5, 5);
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(14, 18, 16, 18));
        p.add(icon, BorderLayout.WEST);
        p.add(text, BorderLayout.CENTER);
        Dimension d = p.getPreferredSize();
        p.setBounds(lp.getWidth() - d.width - 24, lp.getHeight() - d.height - 48, d.width, d.height);
        p.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                hideToast();
            }
        });
        toast = p;
        lp.add(p, JLayeredPane.POPUP_LAYER);
        lp.revalidate();
        lp.repaint();
        toastTimer = new Timer(millis, e -> hideToast());
        toastTimer.setRepeats(false);
        toastTimer.start();
    }

    private void hideToast() {
        if (toast != null) {
            getLayeredPane().remove(toast);
            getLayeredPane().repaint();
            toast = null;
        }
    }

    void info(String html) {
        toast(html, true);
    }

    void warn(String html) {
        toast(html, false);
    }

    boolean confirm(String title, String html, String okText, boolean danger) {
        FormDialog d = new FormDialog(this, title, null);
        d.note(html, danger ? errTag() : new Theme.Tag("", Theme.PRIMARY, Theme.PRIMARY_SOFT));
        return d.open(okText, danger) != null;
    }

    // ------------------------------------------------------------------ llogaria

    private void changePassword() {
        Map<String, String> v = new FormDialog(this, "Ndrysho fjalëkalimin", "Fjalëkalimi i ri vlen nga hyrja e ardhshme.")
                .password("old", "Fjalëkalimi aktual", null)
                .password("new", "Fjalëkalimi i ri", "Të paktën 8 karaktere, me shkronja dhe shifra.")
                .password("again", "Përsëriteni fjalëkalimin e ri", null)
                .require("old", "Shkruani fjalëkalimin aktual.")
                .require("new", "Shkruani fjalëkalimin e ri.")
                .validate(m -> m.get("new").equals(m.get("again")) ? null : "Fjalëkalimet e reja nuk përputhen.")
                .open("Ndrysho");
        if (v == null) {
            return;
        }
        run("Po ndryshohet fjalëkalimi…", () -> client.call(Protocol.CHANGE_PASSWORD,
                Message.of("oldPassword", v.get("old"), "newPassword", v.get("new"))),
                r -> info("Fjalëkalimi u ndryshua me sukses."));
    }

    private void signOut() {
        if (confirm("Dilni nga llogaria?", "Do të ktheheni te dritarja e hyrjes.", "Dil", false)) {
            backToLogin(null, null);
        }
    }

    private void exit() {
        if (!confirm("Mbyllni aplikacionin?", "Sesioni juaj do të mbyllet.", "Mbylle", false)) {
            return;
        }
        setVisible(false);
        new Thread(() -> {
            disconnect();
            System.exit(0);
        }, "gui-logout").start();
    }

    static String roleLabel(String role) {
        return switch (role == null ? "" : role) {
            case "ADMIN" -> "Administrator";
            case "TECHNICIAN" -> "Teknik laboratori";
            default -> "Përdorues";
        };
    }
}
