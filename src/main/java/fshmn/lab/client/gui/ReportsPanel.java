package fshmn.lab.client.gui;

import fshmn.lab.client.TablePrinter;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Raportet e përdorimit, inventarit, mirëmbajtjes, përdoruesve dhe vonesave + eksport CSV. */
final class ReportsPanel extends JPanel implements MainFrame.Refreshable {

    private record Report(String label, String about, String action, boolean period, String csvName,
                          String[] keys, String[] headers) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final Report[] REPORTS = {
            new Report("Përdorimi i pajisjeve", "Sa herë u rezervua dhe huazua çdo pajisje dhe sa për qind e kohës ishte në përdorim.",
                    Protocol.REPORT_USAGE, true, "perdorimi",
                    new String[]{"lab", "type", "units", "reservations", "cancelled", "expired", "loans", "lateReturns", "hoursUsed", "utilizationPct"},
                    new String[]{"Laboratori", "Pajisja", "Njësi", "Rezervime", "Anuluar", "Skaduar", "Huazime", "Vonesa", "Orë përdorimi", "Shfrytëzim %"}),
            new Report("Inventari", "Gjendja aktuale e çdo pajisjeje: sa janë në raft, të huazuara, në mirëmbajtje ose të dëmtuara.",
                    Protocol.REPORT_INVENTORY, false, "inventari",
                    new String[]{"lab", "type", "available", "onLoan", "maintenance", "retired", "damaged", "semaphorePermits"},
                    new String[]{"Laboratori", "Pajisja", "Në raft", "Huazuar", "Mirëmbajtje", "Jashtë përdorimit", "Dëmtuar", "Leje semafori"}),
            new Report("Mirëmbajtja dhe dëmtimet", "Sa dëmtime dhe riparime pati çdo pajisje dhe sa kushtuan.",
                    Protocol.REPORT_MAINTENANCE, true, "mirembajtja",
                    new String[]{"type", "damages", "maintenances", "openNow", "totalCost"},
                    new String[]{"Pajisja", "Dëmtime", "Mirëmbajtje", "Të hapura tani", "Kosto €"}),
            new Report("Përdoruesit më aktivë", "Kush rezervon dhe huazon më shumë, si dhe vonesat dhe dëmtimet sipas përdoruesit.",
                    Protocol.REPORT_TOP_USERS, true, "perdoruesit",
                    new String[]{"username", "fullName", "role", "reservations", "loans", "lateReturns", "damageReports"},
                    new String[]{"Përdoruesi", "Emri", "Roli", "Rezervime", "Huazime", "Vonesa", "Dëmtime"}),
            new Report("Huazimet me vonesë", "Pajisjet që nuk janë kthyer në afat, tani.",
                    Protocol.REPORT_OVERDUE, false, "vonesat",
                    new String[]{"loanId", "username", "type", "inventoryCode", "dueAt", "hoursLate"},
                    new String[]{"Huazimi", "Përdoruesi", "Pajisja", "Njësia", "Afati", "Orë vonesë"}),
    };
    private static final int[] PERIOD_DAYS = {7, 30, 90, 365};

    private final MainFrame f;
    private final JComboBox<Report> choice = new JComboBox<>(REPORTS);
    private final Gui.Table table = Gui.table(new MessageTableModel(REPORTS[0].keys(), REPORTS[0].headers()),
            "Nuk ka të dhëna për këtë periudhë.");
    private final JLabel about = Gui.muted(" ");
    private final JLabel summary = Gui.muted(" ");
    private final CardLayout periodCards = new CardLayout();
    private final JPanel periodBox = new JPanel(periodCards);
    private static final int MAX_BARS = 6;
    private final JPanel chart = new JPanel(new BorderLayout());
    private int days = 30;
    private Report shown;

    ReportsPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);

        choice.setPreferredSize(new Dimension(250, 34));
        choice.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean fc) {
                super.getListCellRendererComponent(l, v, i, s, fc);
                setBorder(Theme.pad(4, 8));
                return this;
            }
        });
        choice.addActionListener(e -> generate());

        periodBox.setOpaque(false);
        periodBox.add(Gui.segmented(1, i -> {
            days = PERIOD_DAYS[i];
            generate();
        }, "7 ditët e fundit", "30 ditë", "3 muaj", "1 vit"), "period");
        periodBox.add(Gui.muted("Gjendja e tanishme"), "now");

        JPanel tools = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        tools.add(Gui.row(choice, periodBox), BorderLayout.WEST);
        tools.add(Gui.rowRight(Gui.secondary("Eksporto CSV", this::export)), BorderLayout.EAST);
        about.setBorder(BorderFactory.createEmptyBorder(10, 8, 12, 0));
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(tools, BorderLayout.NORTH);
        north.add(about, BorderLayout.SOUTH);

        summary.setBorder(BorderFactory.createEmptyBorder(8, 2, 0, 0));
        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(north, BorderLayout.NORTH);
        chart.setOpaque(false);
        JPanel middle = new JPanel(new BorderLayout(0, 12));
        middle.setOpaque(false);
        middle.add(chart, BorderLayout.NORTH);
        middle.add(Gui.scroll(table), BorderLayout.CENTER);
        body.add(middle, BorderLayout.CENTER);
        body.add(summary, BorderLayout.SOUTH);

        add(Gui.page(Gui.pageHeader("Raportet",
                "Zgjidhni raportin dhe periudhën – tabela përditësohet menjëherë. Eksportoni në CSV për Excel."), body));
    }

    @Override
    public void refresh() {
        generate();
    }

    private void generate() {
        if (f == null) {
            return; // thirrje gjatë ndërtimit
        }
        Report r = (Report) choice.getSelectedItem();
        periodCards.show(periodBox, r.period() ? "period" : "now");
        about.setText(r.about());
        LocalDateTime to = LocalDate.now().plusDays(1).atStartOfDay();
        LocalDateTime from = to.minusDays(days);
        Message data = r.period() ? Message.of("from", from.format(Gui.INPUT), "to", to.format(Gui.INPUT)) : null;
        f.run("Po gjenerohet raporti…", () -> f.client.callList(r.action(), data), rows -> {
            MessageTableModel m = new MessageTableModel(r.keys(), r.headers());
            m.setRows(rows);
            table.setModel(m);
            showChart(r, rows);
            shown = r;
            summary.setText(rows.size() + (rows.size() == 1 ? " rresht" : " rreshta")
                    + (r.period() ? "  ·  nga " + Gui.when(from).replace(", 00:00", "") + " deri sot" : "  ·  gjendja tani"));
        });
    }

    /** Grafiku mbi tabelë: 6 rreshtat me vlerën më të madhe për raportin e zgjedhur. */
    private void showChart(Report r, List<Message> rows) {
        String title;
        String unit = "";
        String[] keys;
        String[] series;
        Color[] colors = {Theme.PRIMARY};
        switch (r.action()) {
            case Protocol.REPORT_USAGE -> {
                title = "Orë përdorimi sipas pajisjes";
                unit = " orë";
                keys = new String[]{"hoursUsed"};
                series = new String[]{"Përdorur"};
            }
            case Protocol.REPORT_INVENTORY -> {
                title = "Ku janë njësitë tani";
                keys = new String[]{"available", "onLoan", "maintenance"};
                series = new String[]{"Në raft", "Të huazuara", "Në mirëmbajtje"};
                colors = new Color[]{new Color(0x16A34A), Theme.PRIMARY, new Color(0xD97706)};
            }
            case Protocol.REPORT_MAINTENANCE -> {
                title = "Dëmtime të raportuara sipas pajisjes";
                keys = new String[]{"damages"};
                series = new String[]{"Dëmtime"};
            }
            case Protocol.REPORT_TOP_USERS -> {
                title = "Huazime sipas përdoruesit";
                keys = new String[]{"loans"};
                series = new String[]{"Huazime"};
            }
            default -> {
                title = "Orë vonesë sipas huazimit";
                unit = " orë";
                keys = new String[]{"hoursLate"};
                series = new String[]{"Vonesa"};
            }
        }
        List<BarChart.Row> bars = new ArrayList<>();
        for (Message m : rows) {
            double[] v = new double[keys.length];
            for (int i = 0; i < v.length; i++) {
                v[i] = m.get(keys[i]) instanceof Number n ? n.doubleValue() : 0;
            }
            String label = Protocol.REPORT_TOP_USERS.equals(r.action()) ? m.getString("fullName")
                    : Protocol.REPORT_OVERDUE.equals(r.action())
                    ? m.getString("username") + " · " + m.getString("inventoryCode") : m.getString("type");
            BarChart.Row row = new BarChart.Row(label, v);
            if (row.total() > 0) {
                bars.add(row);
            }
        }
        bars.sort(Comparator.comparingDouble(BarChart.Row::total).reversed());
        chart.removeAll();
        if (!bars.isEmpty()) {
            boolean cut = bars.size() > MAX_BARS;
            JLabel t = Gui.label(title + (cut ? "  (" + MAX_BARS + " më të mëdhatë)" : ""), Theme.BODY_BOLD, Theme.TEXT);
            t.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.add(t, BorderLayout.NORTH);
            p.add(new BarChart(cut ? bars.subList(0, MAX_BARS) : bars, series, colors, unit), BorderLayout.CENTER);
            chart.add(Gui.card(p));
        }
        chart.revalidate();
        chart.repaint();
    }

    private void export() {
        MessageTableModel m = (MessageTableModel) table.getModel();
        if (shown == null || m.getRowCount() == 0) {
            f.warn("Raporti është bosh – s'ka çfarë të eksportohet.");
            return;
        }
        Report r = shown;
        f.run("Po eksportohet…", () -> TablePrinter.exportCsv(r.csvName(), m.rows(), r.keys(), r.headers()),
                (Path p) -> f.info("<b>Raporti u ruajt.</b><br>" + p.toAbsolutePath()));
    }
}
