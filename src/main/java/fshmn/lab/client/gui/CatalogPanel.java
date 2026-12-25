package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.RowFilter;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Graphics;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static fshmn.lab.client.gui.MessageTableModel.date;
import static fshmn.lab.client.gui.MessageTableModel.id;
import static fshmn.lab.client.gui.MessageTableModel.strong;
import static fshmn.lab.client.gui.MessageTableModel.tag;
import static fshmn.lab.client.gui.MessageTableModel.text;

/**
 * Katalogu: majtas lista e pajisjeve (me kërkim të menjëhershëm), djathtas detajet e pajisjes së zgjedhur,
 * njësitë fizike dhe të gjitha veprimet (rezervo, huazo, raporto dëmtim, mirëmbajtje…).
 */
final class CatalogPanel extends JPanel implements MainFrame.Refreshable {
    private final MainFrame f;
    private final MessageTableModel types = new MessageTableModel(
            strong("name", "Pajisja"), text("lab", "Laboratori", 165), tag("avail", "Disponueshmëria", "avail"));
    private final MessageTableModel units = new MessageTableModel(
            new MessageTableModel.Col("inventoryCode", "Kodi", MessageTableModel.Kind.STRONG, null, 130),
            tag("status", "Statusi"), tag("condition", "Gjendja"), text("serialNo", "Nr. serik", 130));
    private final Gui.Table typeTable = Gui.table(types, "Asnjë pajisje nuk përputhet me kërkimin.");
    private final Gui.Table unitTable = Gui.table(units, "Kjo pajisje nuk ka ende njësi në inventar.");
    private final TableRowSorter<MessageTableModel> sorter = new TableRowSorter<>(types);

    // detajet
    private final CardLayout detailCards = new CardLayout();
    private final JPanel detail = new JPanel(detailCards);
    private final JLabel dName = Gui.label(" ", Theme.H2, Theme.TEXT);
    private final JLabel dSub = Gui.muted(" ");
    private final JLabel dDesc = Gui.label(" ", Theme.BODY, Theme.TEXT);
    private final JPanel dStats = Gui.row();
    private final Gui.Btn reserveBtn = Gui.primary("Rezervo…", this::reserve);
    private final Gui.Btn walkInBtn = Gui.secondary("Huazo tani…", this::walkIn);
    private final Gui.Btn damageBtn = Gui.secondary("Raporto dëmtim", this::reportDamage);
    private final Gui.Btn maintBtn = Gui.secondary("Mirëmbajtje", this::startMaintenance);
    private final Gui.Btn historyBtn = Gui.secondary("Historiku", this::history);
    private final Gui.Btn retireBtn = Gui.ghost("Nxirr nga përdorimi", this::retire);
    private Message current; // pajisja e zgjedhur (me të dhënat e plota)

    CatalogPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);

        typeTable.setRowSorter(sorter);
        Gui.HintField search = Gui.searchField("Kërko pajisje, laborator ose kategori…", this::filter);
        search.setPreferredSize(new java.awt.Dimension(300, 36));
        JComponent header = f.admin
                ? Gui.pageHeader("Katalogu i pajisjeve", "Zgjidhni një pajisje për të parë njësitë dhe për ta rezervuar.",
                search, Gui.secondary("+ Laborator", this::addLab), Gui.secondary("+ Lloj pajisjeje", this::addType))
                : Gui.pageHeader("Katalogu i pajisjeve", "Zgjidhni një pajisje për të parë njësitë dhe për ta rezervuar.",
                search);

        // ---- majtas: lista
        JPanel left = new JPanel(new BorderLayout());
        left.setOpaque(false);
        left.add(Gui.scroll(typeTable), BorderLayout.CENTER);

        // ---- djathtas: detajet
        JPanel empty = new JPanel(new BorderLayout());
        empty.setOpaque(false);
        JLabel hint = Gui.label("<html><center>←<br><br>Zgjidhni një pajisje nga lista<br>"
                + "<span style='color:#64748B'>për të parë disponueshmërinë dhe për ta rezervuar</span></center></html>",
                Theme.BODY, Theme.TEXT);
        hint.setHorizontalAlignment(JLabel.CENTER);
        empty.add(hint);
        detail.setOpaque(false);
        detail.add(Gui.card(empty), "empty");
        detail.add(Gui.card(buildDetail()), "detail");

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, detail);
        split.setResizeWeight(0.48);
        split.setOpaque(false);
        split.setDividerSize(16);
        split.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    @Override
                    public void paint(Graphics g) {
                        // ndarës i padukshëm, vetëm hapësirë
                    }
                };
            }
        });
        split.setBorder(null); // pas setUI, sepse UI-ja vendos kornizën e vet
        split.setDividerLocation(500);

        add(Gui.page(header, split), BorderLayout.CENTER);

        Gui.onSelect(typeTable, this::loadDetail);
        Gui.onSelect(unitTable, this::updateButtons);
        Gui.onDoubleClick(typeTable, this::reserve);
        updateButtons();
    }

    private JComponent buildDetail() {
        dDesc.setForeground(Theme.MUTED);
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[]{dName, dSub, dDesc, dStats}) {
            c.setAlignmentX(LEFT_ALIGNMENT);
        }
        head.add(dName);
        head.add(Box.createVerticalStrut(2));
        head.add(dSub);
        head.add(Box.createVerticalStrut(8));
        head.add(dDesc);
        head.add(Box.createVerticalStrut(14));
        ((java.awt.FlowLayout) dStats.getLayout()).setHgap(0);
        head.add(dStats);
        head.add(Box.createVerticalStrut(14));
        JPanel actions = Gui.row(reserveBtn, walkInBtn, Gui.ghost("Orari i 7 ditëve", this::schedule));
        ((java.awt.FlowLayout) actions.getLayout()).setHgap(0);
        actions.setAlignmentX(LEFT_ALIGNMENT);
        spaced(actions);
        head.add(actions);
        head.add(Box.createVerticalStrut(18));
        JPanel unitsText = new JPanel();
        unitsText.setOpaque(false);
        unitsText.setLayout(new BoxLayout(unitsText, BoxLayout.Y_AXIS));
        unitsText.add(Gui.label("Njësitë fizike", Theme.BODY_BOLD, Theme.TEXT));
        JLabel unitsHint = Gui.muted("Zgjidhni një njësi për të raportuar dëmtim" + (f.staff ? " ose për mirëmbajtje." : "."));
        unitsHint.setAlignmentX(LEFT_ALIGNMENT);
        JPanel unitsHead = new JPanel(new BorderLayout());
        unitsHead.setOpaque(false);
        unitsHead.setAlignmentX(LEFT_ALIGNMENT);
        unitsHead.add(unitsText, BorderLayout.WEST);
        JPanel manage = Gui.rowRight();
        if (f.staff) {
            manage.add(Gui.ghost("+ Njësi e re", this::addUnit));
        }
        if (f.admin) {
            manage.add(retireBtn);
        }
        unitsHead.add(manage, BorderLayout.EAST);
        head.add(unitsHead);
        head.add(unitsHint);
        head.add(Box.createVerticalStrut(8));

        JPanel unitActions = Gui.row(damageBtn);
        if (f.staff) {
            unitActions.add(maintBtn);
            unitActions.add(historyBtn);
        }
        ((java.awt.FlowLayout) unitActions.getLayout()).setHgap(0);
        spaced(unitActions);
        unitActions.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));

        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(head, BorderLayout.NORTH);
        p.add(Gui.scroll(unitTable), BorderLayout.CENTER);
        p.add(unitActions, BorderLayout.SOUTH);
        return p;
    }

    private static void spaced(JPanel row) {
        java.awt.Component[] cs = row.getComponents();
        row.removeAll();
        for (int i = 0; i < cs.length; i++) {
            if (i > 0) {
                row.add(Box.createHorizontalStrut(8));
            }
            row.add(cs[i]);
        }
    }

    // ------------------------------------------------------------------ të dhënat

    @Override
    public void refresh() {
        Long keep = current == null ? null : current.getLong("id");
        f.run("Po ngarkohet katalogu…", () -> f.client.callList(Protocol.TYPE_LIST, Message.of("search", "")), rows -> {
            for (Message m : rows) {
                m.put("avail", m.get("onShelfUnits") + "/" + m.get("operationalUnits"));
            }
            types.setRows(rows);
            boolean found = false;
            if (keep != null) {
                for (int i = 0; i < rows.size(); i++) {
                    if (keep.equals(rows.get(i).getLong("id"))) {
                        int view = typeTable.convertRowIndexToView(i);
                        if (view >= 0) {
                            typeTable.setRowSelectionInterval(view, view);
                            found = true;
                        }
                        break;
                    }
                }
            }
            if (!found) {
                current = null;
                detailCards.show(detail, "empty");
            }
        });
    }

    private void filter(String q) {
        if (q.isEmpty()) {
            sorter.setRowFilter(null);
            return;
        }
        String needle = q.toLowerCase(Locale.ROOT);
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends MessageTableModel, ? extends Integer> e) {
                Message m = e.getModel().rowAt(e.getIdentifier());
                for (String k : new String[]{"name", "lab", "category"}) {
                    String v = m.getString(k);
                    if (v != null && v.toLowerCase(Locale.ROOT).contains(needle)) {
                        return true;
                    }
                }
                return false;
            }
        });
    }

    private void loadDetail() {
        Message sel = Gui.selected(typeTable);
        if (sel == null) {
            return;
        }
        Long id = sel.getLong("id");
        f.run("Po ngarkohen njësitë…", () -> f.client.callObject(Protocol.TYPE_GET, Message.of("typeId", id)), r -> {
            Message t = r.getMessage("type");
            Message now = Gui.selected(typeTable);
            if (now == null || !id.equals(now.getLong("id"))) {
                return; // përdoruesi ka zgjedhur ndërkohë diçka tjetër
            }
            current = t;
            dName.setText(t.getString("name"));
            dSub.setText(t.getString("lab") + (t.getString("category") == null ? "" : "  ·  " + t.getString("category")));
            String desc = t.getString("description");
            dDesc.setText(desc == null || desc.isBlank() ? " "
                    : "<html><div style='width:420px'>" + desc + "</div></html>");
            int onShelf = intOf(t.get("onShelfUnits"));
            dStats.removeAll();
            dStats.add(Gui.stat("në raft tani", String.valueOf(onShelf), onShelf > 0 ? Theme.SUCCESS : Theme.WARNING));
            dStats.add(Gui.stat("operative", Gui.num(t.get("operationalUnits")), Theme.TEXT));
            dStats.add(Gui.stat("huazim maksimal", Gui.num(t.get("maxLoanHours")) + " orë", Theme.TEXT));
            if (f.staff) {
                dStats.add(Gui.stat("leje semafori", Gui.num(r.get("semaphorePermits")), Theme.PRIMARY));
            }
            dStats.revalidate();
            units.setRows(r.getMessageList("units"));
            walkInBtn.setToolTipText(onShelf > 0 ? "Merrni pajisjen tani, pa rezervim paraprak"
                    : "Asnjë njësi nuk është në raft tani – rezervoni për më vonë");
            detailCards.show(detail, "detail");
            updateButtons();
        });
    }

    private static int intOf(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private void updateButtons() {
        boolean type = current != null;
        boolean unit = Gui.selected(unitTable) != null;
        reserveBtn.setEnabled(type && intOf(current.get("operationalUnits")) > 0);
        walkInBtn.setEnabled(type && intOf(current.get("onShelfUnits")) > 0);
        damageBtn.setEnabled(unit);
        maintBtn.setEnabled(unit);
        historyBtn.setEnabled(unit);
        retireBtn.setEnabled(unit);
    }

    private Message selectedUnit() {
        return Gui.selected(unitTable);
    }

    // ------------------------------------------------------------------ veprimet

    private void reserve() {
        Message t = current;
        if (t == null || !reserveBtn.isEnabled()) {
            return;
        }
        IntervalPicker picker = new IntervalPicker(Math.max(1, intOf(t.get("maxLoanHours"))));
        JLabel avail = Gui.label(" ", Theme.BODY_BOLD, Theme.MUTED);
        AtomicLong seq = new AtomicLong();
        Timer debounce = new Timer(300, e -> checkAvailability(t, picker, avail, seq));
        debounce.setRepeats(false);
        picker.onChange(debounce::restart);
        checkAvailability(t, picker, avail, seq);

        Map<String, String> v = new FormDialog(this, "Rezervo: " + t.getString("name"), t.getString("lab"))
                .component(null, "Kur ju duhet?", picker, null, null)
                .component(null, null, avail, null, null)
                .text("purpose", "Qëllimi (opsional)", "", "P.sh. \"Ushtrime laboratorike – Biologji II\"")
                .note("Pajisjen mund ta merrni nga 15 minuta para fillimit. Nëse nuk merret brenda 30 minutave, "
                        + "rezervimi anulohet automatikisht.", new Theme.Tag("", Theme.PRIMARY, Theme.PRIMARY_SOFT))
                .validate(m -> picker.inPast() ? "Zgjidhni një orë në të ardhmen." : null)
                .open("Konfirmo rezervimin");
        debounce.stop();
        if (v == null) {
            return;
        }
        String start = picker.start().format(Gui.INPUT), end = picker.end().format(Gui.INPUT);
        f.run("Po rezervohet…", () -> f.client.callObject(Protocol.RESERVE, Message.of("typeId", t.get("id"),
                "start", start, "end", end, "purpose", Gui.nullIfBlank(v.get("purpose")))), r -> {
            f.info("<b>Rezervimi u krijua.</b><br>" + r.getString("type") + " · njësia <b>" + r.getString("inventoryCode")
                    + "</b><br>" + Gui.when(picker.start()) + " → " + Gui.when(picker.end())
                    + "<br><span style='color:#64748B'>E gjeni te \"Rezervimet e mia\".</span>");
            refresh();
        });
    }

    /** Kontrollon disponueshmërinë në sfond sa herë ndryshon intervali; përgjigjet e vjetra injorohen. */
    private void checkAvailability(Message t, IntervalPicker picker, JLabel out, AtomicLong seq) {
        if (picker.inPast()) {
            out.setText(" ");
            return;
        }
        long my = seq.incrementAndGet();
        String start = picker.start().format(Gui.INPUT), end = picker.end().format(Gui.INPUT);
        out.setForeground(Theme.MUTED);
        out.setText("Po kontrollohet disponueshmëria…");
        f.run(null, () -> f.client.callObject(Protocol.AVAILABILITY,
                Message.of("typeId", t.get("id"), "start", start, "end", end)), a -> {
            if (seq.get() != my) {
                return;
            }
            int free = intOf(a.get("freeUnits"));
            if (free > 0) {
                out.setForeground(Theme.SUCCESS);
                out.setText("●  " + free + (free == 1 ? " njësi e lirë" : " njësi të lira") + " në këtë interval");
            } else {
                out.setForeground(Theme.DANGER);
                out.setText("●  Asnjë njësi e lirë në këtë interval – provoni një orë tjetër");
            }
        });
    }

    private void walkIn() {
        Message t = current;
        if (t == null) {
            return;
        }
        int max = Math.max(1, intOf(t.get("maxLoanHours")));
        Map<String, String> v = new FormDialog(this, "Huazo tani: " + t.getString("name"),
                "Merrni pajisjen menjëherë nga rafti, pa rezervim paraprak.")
                .number("hours", "Për sa orë?", Math.min(2, max), 1, max, "Maksimumi për këtë pajisje: " + max + " orë.")
                .text("purpose", "Qëllimi (opsional)", "", null)
                .open("Huazo");
        if (v == null) {
            return;
        }
        f.run("Po huazohet…", () -> f.client.callObject(Protocol.LOAN_WALKIN, Message.of("typeId", t.get("id"),
                "hours", v.get("hours"), "purpose", Gui.nullIfBlank(v.get("purpose")))), l -> {
            f.info("<b>Huazimi u regjistrua.</b><br>Merrni njësinë <b>" + l.getString("inventoryCode")
                    + "</b>.<br>Afati i kthimit: " + Gui.whenIso(l.get("dueAt")));
            refresh();
        });
    }

    private void schedule() {
        Message t = current;
        if (t == null) {
            return;
        }
        f.run("Po ngarkohet orari…", () -> f.client.callList(Protocol.RESERVATION_SCHEDULE,
                Message.of("typeId", t.get("id"))), rows -> {
            JPanel body = new JPanel(new BorderLayout(0, 14));
            body.setOpaque(false);
            java.util.List<Message> active = units.rows().stream()
                    .filter(u -> !"RETIRED".equals(u.getString("status"))).toList();
            body.add(new ScheduleView(active, rows, f.user.getString("username")), BorderLayout.NORTH);
            javax.swing.JScrollPane list = Gui.tableOf(rows, "Asnjë rezervim në 7 ditët e ardhshme – pajisja është plotësisht e lirë.",
                    strong("inventoryCode", "Njësia"), date("start", "Nga"), date("end", "Deri"),
                    tag("status", "Statusi"), text("username", "Rezervuar nga"));
            list.setPreferredSize(new java.awt.Dimension(860, 170));
            body.add(list, BorderLayout.CENTER);
            Gui.showTable(this, "Orari: " + t.getString("name"),
                    "Çdo rresht është një njësi; blloqet janë të zëna, hapësira bosh është e lirë.", body);
        });
    }

    private void reportDamage() {
        Message u = selectedUnit();
        if (u == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Raporto dëmtim", "Njësia " + u.getString("inventoryCode"))
                .area("description", "Çfarë nuk funksionon?", "", "Përshkruani shkurt problemin.")
                .choice("severity", "Sa i rëndë është?", "MEDIUM", new String[]{"LOW", "MEDIUM", "HIGH"},
                        new String[]{"I lehtë – pajisja punon", "Mesatar – punon me vështirësi", "I rëndë – nuk punon"},
                        "Dëmtimet e rënda e dërgojnë njësinë automatikisht në mirëmbajtje.")
                .require("description", "Shkruani një përshkrim të dëmtimit.")
                .open("Dërgo raportin");
        if (v == null) {
            return;
        }
        f.run("Po raportohet…", () -> f.client.callObject(Protocol.DAMAGE_REPORT, Message.of("unitId", u.get("id"),
                "description", v.get("description"), "severity", v.get("severity"))), r -> {
            f.info("<b>Raporti u dërgua.</b> Faleminderit!"
                    + (r.getBoolean("autoMaintenance", false) ? "<br>Njësia u dërgua automatikisht në mirëmbajtje." : ""));
            refresh();
        });
    }

    private void addUnit() {
        Message t = current;
        if (t == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Shto njësi në inventar", t.getString("name"))
                .text("code", "Kodi i inventarit", "", "Kod unik, p.sh. MIK-03")
                .text("serial", "Numri serik (opsional)", "", null)
                .choice("condition", "Gjendja", "NEW", "NEW", "GOOD", "FAIR")
                .text("acquired", "Data e blerjes", LocalDate.now().toString(), "Formati: vvvv-mm-dd")
                .require("code", "Kodi i inventarit është i detyrueshëm.")
                .open("Shto njësinë");
        if (v == null) {
            return;
        }
        f.run("Po shtohet njësia…", () -> f.client.callObject(Protocol.UNIT_ADD, Message.of("typeId", t.get("id"),
                "inventoryCode", v.get("code"), "serialNo", Gui.nullIfBlank(v.get("serial")),
                "condition", v.get("condition"), "acquiredOn", Gui.nullIfBlank(v.get("acquired")))), u -> {
            f.info("Njësia <b>" + u.getString("inventoryCode") + "</b> u shtua në inventar.");
            refresh();
        });
    }

    private void startMaintenance() {
        Message u = selectedUnit();
        if (u == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Dërgo në mirëmbajtje", "Njësia " + u.getString("inventoryCode"))
                .choice("kind", "Lloji i punës", "INSPECTION", "INSPECTION", "REPAIR", "CALIBRATION", "CLEANING")
                .area("description", "Përshkrimi", "", null)
                .note("Rezervimet e ardhshme të kësaj njësie zhvendosen automatikisht te një njësi tjetër e lirë; "
                        + "nëse s'ka, anulohen.", new Theme.Tag("", Theme.WARNING, Theme.WARNING_SOFT))
                .require("description", "Shkruani një përshkrim.")
                .open("Dërgo në mirëmbajtje");
        if (v == null) {
            return;
        }
        f.run("Po dërgohet në mirëmbajtje…", () -> f.client.callObject(Protocol.MAINT_START,
                Message.of("unitId", u.get("id"), "kind", v.get("kind"), "description", v.get("description"))), r -> {
            f.info("<b>Mirëmbajtja filloi.</b><br>Rezervime të zhvendosura: " + r.get("reservationsReassigned")
                    + " · të anuluara: " + r.get("reservationsCancelled"));
            refresh();
        });
    }

    private void history() {
        Message u = selectedUnit();
        if (u == null) {
            return;
        }
        f.run("Po ngarkohet historiku…", () -> f.client.callObject(Protocol.UNIT_HISTORY,
                Message.of("unitId", u.get("id"))), h -> {
            JTabbedPane tp = new JTabbedPane();
            tp.addTab("Huazimet", Gui.tableOf(h.getMessageList("loans"), "Kjo njësi nuk është huazuar ende.",
                    id("id"), text("username", "Përdoruesi"), date("borrowedAt", "Marrë"), date("dueAt", "Afati"),
                    date("returnedAt", "Kthyer"), tag("returnCondition", "Gjendja"), tag("status", "Statusi", "loan")));
            tp.addTab("Dëmtimet", Gui.tableOf(h.getMessageList("damages"), "Asnjë dëmtim i raportuar.",
                    id("id"), tag("severity", "Rëndësia"), tag("status", "Statusi", "damage"),
                    text("reporter", "Raportuar nga"), date("reportedAt", "Data"), text("description", "Përshkrimi")));
            tp.addTab("Mirëmbajtjet", Gui.tableOf(h.getMessageList("maintenance"), "Asnjë mirëmbajtje.",
                    id("id"), tag("kind", "Lloji"), tag("status", "Statusi"), date("startedAt", "Filluar"),
                    date("finishedAt", "Përfunduar"), MessageTableModel.num("cost", "Kosto €"), text("result", "Rezultati")));
            Gui.showTable(this, "Historiku i njësisë " + u.getString("inventoryCode"), current == null ? null
                    : current.getString("name"), tp);
        });
    }

    private void retire() {
        Message u = selectedUnit();
        if (u == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Nxirr nga përdorimi", "Njësia " + u.getString("inventoryCode"))
                .text("reason", "Arsyeja", "", "P.sh. \"E vjetruar, nuk riparohet\"")
                .note("Ky veprim është <b>i përhershëm</b>. Rezervimet e ardhshme zhvendosen ose anulohen.",
                        new Theme.Tag("", Theme.DANGER, Theme.DANGER_SOFT))
                .require("reason", "Shkruani arsyen.")
                .open("Nxirr nga përdorimi", true);
        if (v == null) {
            return;
        }
        f.run("Po nxirret…", () -> f.client.callObject(Protocol.UNIT_RETIRE,
                Message.of("unitId", u.get("id"), "reason", v.get("reason"))), r -> {
            f.info("Njësia u nxor nga përdorimi.<br>Rezervime të zhvendosura: " + r.get("reservationsReassigned")
                    + " · të anuluara: " + r.get("reservationsCancelled"));
            refresh();
        });
    }

    private void addLab() {
        Map<String, String> v = new FormDialog(this, "Laborator i ri", null)
                .text("name", "Emri", "", "P.sh. Laboratori i Kimisë Analitike")
                .text("building", "Ndërtesa", "", null)
                .text("room", "Salla", "", null)
                .area("description", "Përshkrimi (opsional)", "", null)
                .require("name", "Emri është i detyrueshëm.")
                .open("Krijo laboratorin");
        if (v == null) {
            return;
        }
        f.run("Po krijohet…", () -> f.client.callObject(Protocol.LAB_CREATE, Message.of("name", v.get("name"),
                "building", v.get("building"), "room", v.get("room"), "description", v.get("description"))),
                l -> f.info("Laboratori <b>" + l.getString("name") + "</b> u krijua."));
    }

    private void addType() {
        f.run("Po ngarkohen laboratorët…", () -> f.client.callList(Protocol.LAB_LIST, null), labs -> {
            if (labs.isEmpty()) {
                f.warn("Krijoni së pari një laborator.");
                return;
            }
            String[] ids = labs.stream().map(l -> String.valueOf(l.get("id"))).toArray(String[]::new);
            String[] names = labs.stream().map(l -> l.getString("name")).toArray(String[]::new);
            Map<String, String> v = new FormDialog(this, "Lloj i ri pajisjeje", "Pas krijimit, shtoni njësitë fizike.")
                    .choice("lab", "Laboratori", ids[0], ids, names, null)
                    .text("name", "Emri", "", "P.sh. Spektrofotometër UV-Vis")
                    .text("category", "Kategoria", "", "P.sh. Optikë, Elektronikë, Kimi")
                    .area("description", "Përshkrimi (opsional)", "", null)
                    .number("hours", "Kohëzgjatja maksimale e huazimit (orë)", 72, 1, 720, null)
                    .require("name", "Emri është i detyrueshëm.")
                    .open("Krijo");
            if (v == null) {
                return;
            }
            f.run("Po krijohet…", () -> f.client.callObject(Protocol.TYPE_CREATE, Message.of("labId", v.get("lab"),
                    "name", v.get("name"), "category", v.get("category"), "description", v.get("description"),
                    "maxLoanHours", v.get("hours"))), t -> {
                f.info("Lloji <b>" + t.getString("name") + "</b> u krijua. Zgjidheni dhe shtoni njësi me \"+ Njësi e re\".");
                refresh();
            });
        });
    }
}
