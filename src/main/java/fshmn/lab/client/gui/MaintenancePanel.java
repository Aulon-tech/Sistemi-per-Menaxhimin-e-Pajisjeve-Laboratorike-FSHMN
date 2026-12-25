package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.Map;

import static fshmn.lab.client.gui.MessageTableModel.date;
import static fshmn.lab.client.gui.MessageTableModel.id;
import static fshmn.lab.client.gui.MessageTableModel.num;
import static fshmn.lab.client.gui.MessageTableModel.strong;
import static fshmn.lab.client.gui.MessageTableModel.tag;
import static fshmn.lab.client.gui.MessageTableModel.text;

/** Mirëmbajtja (stafi): raportet e dëmtimeve → riparimi → përfundimi. */
final class MaintenancePanel extends JPanel implements MainFrame.Refreshable {
    private final MainFrame f;
    private final MessageTableModel damage = new MessageTableModel(
            id("id"), strong("inventoryCode", "Njësia"), tag("severity", "Rëndësia"), tag("status", "Statusi", "damage"),
            text("reporter", "Raportuar nga", 100), date("reportedAt", "Data"), text("description", "Përshkrimi", 200));
    private final MessageTableModel maint = new MessageTableModel(
            id("id"), strong("inventoryCode", "Njësia"), tag("kind", "Lloji"), tag("status", "Statusi"),
            date("startedAt", "Filluar"), date("finishedAt", "Përfunduar"), num("cost", "Kosto €"),
            text("technician", "Tekniku", 90), text("description", "Përshkrimi", 200));
    private final Gui.Table damageTable = Gui.table(damage, "Asnjë raport dëmtimi i hapur.");
    private final Gui.Table maintTable = Gui.table(maint, "Asnjë mirëmbajtje në proces.");
    private final Gui.Btn repairBtn = Gui.primary("Fillo riparimin…", this::repairFromDamage);
    private final Gui.Btn completeBtn = Gui.primary("Përfundo mirëmbajtjen…", this::complete);
    private static final String[] DAMAGE_FILTER = {"OPEN", "IN_REPAIR", "RESOLVED", null};
    private String damageStatus = "OPEN";
    private boolean openOnly = true;

    MaintenancePanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);

        JComponent damageSection = section("1. Raportet e dëmtimeve",
                Gui.segmented(i -> {
                    damageStatus = DAMAGE_FILTER[i];
                    refresh();
                }, "Të hapura", "Në riparim", "Zgjidhur", "Të gjitha"),
                damageTable, Gui.row(repairBtn, Gui.muted("   Zgjidhni një raport të hapur për të filluar riparimin.")));
        JComponent maintSection = section("2. Mirëmbajtjet",
                Gui.segmented(i -> {
                    openOnly = i == 0;
                    refresh();
                }, "Në proces", "Të gjitha"),
                maintTable, Gui.row(completeBtn, Gui.muted("   Kur puna mbaron, njësia kthehet në raft ose nxirret nga përdorimi.")));

        JPanel body = new JPanel(new GridLayout(2, 1, 0, 18));
        body.setOpaque(false);
        body.add(damageSection);
        body.add(maintSection);
        add(Gui.page(Gui.pageHeader("Mirëmbajtja",
                "Raportet e dëmtimeve kthehen në riparime; përfundoni riparimin që njësia të kthehet në përdorim.",
                Gui.ghost("Rifresko", this::refresh)), body));

        Gui.onSelect(damageTable, this::updateButtons);
        Gui.onSelect(maintTable, this::updateButtons);
        updateButtons();
    }

    private static JComponent section(String title, JComponent filter, JComponent table, JPanel actions) {
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        head.add(Gui.label(title, Theme.H2, Theme.TEXT), BorderLayout.WEST);
        head.add(filter, BorderLayout.EAST);
        ((java.awt.FlowLayout) actions.getLayout()).setHgap(0);
        actions.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(head, BorderLayout.NORTH);
        p.add(Gui.scroll(table), BorderLayout.CENTER);
        p.add(actions, BorderLayout.SOUTH);
        return p;
    }

    @Override
    public void refresh() {
        boolean open = openOnly;
        String status = damageStatus;
        f.run("Po ngarkohen mirëmbajtjet…", () -> f.client.callList(Protocol.MAINT_LIST, Message.of("openOnly", open)),
                rows -> {
                    maint.setRows(rows);
                    maintTable.setEmptyText(open ? "Asnjë mirëmbajtje në proces." : "Nuk ka mirëmbajtje të regjistruara.");
                    updateButtons();
                });
        f.run("Po ngarkohen dëmtimet…", () -> f.client.callList(Protocol.DAMAGE_LIST, Message.of("status", status)),
                rows -> {
                    damage.setRows(rows);
                    damageTable.setEmptyText("OPEN".equals(status) ? "Asnjë raport dëmtimi i hapur."
                            : "Nuk ka raporte me këtë status.");
                    updateButtons();
                });
    }

    private void updateButtons() {
        Message d = Gui.selected(damageTable);
        Message m = Gui.selected(maintTable);
        repairBtn.setEnabled(d != null && "OPEN".equals(d.getString("status")));
        completeBtn.setEnabled(m != null && "OPEN".equals(m.getString("status")));
    }

    private void complete() {
        Message m = Gui.selected(maintTable);
        if (m == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Përfundo mirëmbajtjen",
                Theme.label(m.getString("kind")) + " · njësia " + m.getString("inventoryCode"))
                .choice("outcome", "Rezultati", "REPAIRED", new String[]{"REPAIRED", "UNREPAIRABLE"},
                        new String[]{"U riparua – kthehet në raft", "Nuk riparohet – nxirret nga përdorimi"}, null)
                .choice("condition", "Gjendja pas punës", "GOOD", "GOOD", "FAIR", "NEW")
                .text("cost", "Kostoja në € (opsionale)", "", "P.sh. 45.50")
                .area("result", "Shënime", "", "Çfarë u bë?")
                .validate(x -> {
                    String c = x.get("cost");
                    if (c.isBlank()) {
                        return null;
                    }
                    try {
                        return Double.parseDouble(c.replace(',', '.')) < 0 ? "Kostoja s'mund të jetë negative." : null;
                    } catch (NumberFormatException e) {
                        return "Kostoja duhet të jetë numër, p.sh. 45.50";
                    }
                })
                .open("Përfundo");
        if (v == null) {
            return;
        }
        String cost = v.get("cost").isBlank() ? null : v.get("cost").replace(',', '.');
        f.run("Po përfundohet…", () -> f.client.callObject(Protocol.MAINT_COMPLETE, Message.of("maintenanceId", m.get("id"),
                "outcome", v.get("outcome"), "condition", v.get("condition"), "cost", cost,
                "result", Gui.nullIfBlank(v.get("result")))), r -> {
            f.info("<b>Mirëmbajtja u përfundua.</b><br>" + ("REPAIRED".equals(v.get("outcome"))
                    ? "Njësia " + m.getString("inventoryCode") + " është sërish në raft."
                    : "Njësia " + m.getString("inventoryCode") + " u nxor nga përdorimi."));
            refresh();
        });
    }

    private void repairFromDamage() {
        Message d = Gui.selected(damageTable);
        if (d == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Fillo riparimin", "Njësia " + d.getString("inventoryCode")
                + " · dëmtim " + Theme.label(d.getString("severity")).toLowerCase())
                .area("description", "Përshkrimi i punës", "Riparim: " + d.getString("description"), null)
                .note("Njësia hiqet nga përdorimi gjatë riparimit. Rezervimet e saj zhvendosen te njësi të tjera "
                        + "ose anulohen.", new Theme.Tag("", Theme.WARNING, Theme.WARNING_SOFT))
                .require("description", "Shkruani përshkrimin e punës.")
                .open("Fillo riparimin");
        if (v == null) {
            return;
        }
        f.run("Po fillon riparimi…", () -> f.client.callObject(Protocol.MAINT_START, Message.of("unitId", d.get("unitId"),
                "kind", "REPAIR", "description", v.get("description"), "damageReportId", d.get("id"))), r -> {
            f.info("<b>Riparimi filloi.</b><br>Rezervime të zhvendosura: " + r.get("reservationsReassigned")
                    + " · të anuluara: " + r.get("reservationsCancelled"));
            refresh();
        });
    }
}
