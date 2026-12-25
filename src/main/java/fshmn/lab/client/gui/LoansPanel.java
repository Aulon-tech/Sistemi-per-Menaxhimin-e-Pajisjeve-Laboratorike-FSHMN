package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.Map;

import static fshmn.lab.client.gui.MessageTableModel.date;
import static fshmn.lab.client.gui.MessageTableModel.id;
import static fshmn.lab.client.gui.MessageTableModel.strong;
import static fshmn.lab.client.gui.MessageTableModel.tag;
import static fshmn.lab.client.gui.MessageTableModel.text;

/** Huazimet: përdoruesi sheh të vetat; stafi sheh edhe të gjitha huazimet e hapura. */
final class LoansPanel extends JPanel implements MainFrame.Refreshable {
    private final MainFrame f;
    private final MessageTableModel model = new MessageTableModel(
            id("id"), strong("type", "Pajisja"), text("inventoryCode", "Njësia", 115), text("username", "Përdoruesi", 90),
            date("borrowedAt", "Marrë"), date("dueAt", "Afati i kthimit"), date("returnedAt", "Kthyer"),
            tag("status", "Statusi", "loan"));
    private final Gui.Table table = Gui.table(model, "Nuk keni pajisje të huazuara tani.");
    private final Gui.Btn returnBtn = Gui.primary("Kthe pajisjen…", this::returnLoan);
    private int mode; // 0 = aktive, 1 = historiku, 2 = të gjitha të hapurat (stafi)

    LoansPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);
        if (f.staff) {
            mode = 2;
        }

        JPanel tools = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        tools.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        tools.add(f.staff
                ? Gui.segmented(i -> {
                    mode = i == 0 ? 2 : i - 1;
                    refresh();
                }, "Të gjitha të hapurat", "Të miat", "Historiku im")
                : Gui.segmented(i -> {
                    mode = i;
                    refresh();
                }, "Aktive", "Historiku"), BorderLayout.WEST);
        tools.add(Gui.rowRight(Gui.ghost("Rifresko", this::refresh)), BorderLayout.EAST);

        JPanel actions = Gui.row(returnBtn,
                Gui.muted("   Statusi \"Me vonesë\" do të thotë që afati ka kaluar – kthejeni sa më shpejt."));
        ((java.awt.FlowLayout) actions.getLayout()).setHgap(0);
        actions.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));

        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(tools, BorderLayout.NORTH);
        body.add(Gui.scroll(table), BorderLayout.CENTER);
        body.add(actions, BorderLayout.SOUTH);

        add(Gui.page(Gui.pageHeader(f.staff ? "Huazimet" : "Huazimet e mia",
                f.staff ? "Regjistroni kthimin e pajisjeve dhe ndiqni huazimet me vonesë."
                        : "Pajisjet që keni marrë. Kur e ktheni, tregoni gjendjen e saj."), body));
        if (!f.staff) {
            table.removeColumn(table.getColumn("Përdoruesi")); // studenti sheh vetëm të vetat
        }
        Gui.onSelect(table, this::updateButtons);
        Gui.onDoubleClick(table, () -> {
            if (returnBtn.isEnabled()) {
                returnLoan();
            }
        });
        updateButtons();
    }

    @Override
    public void refresh() {
        int m = mode;
        f.run("Po ngarkohen huazimet…", () -> m == 2
                ? f.client.callList(Protocol.LOAN_OPEN, null)
                : f.client.callList(Protocol.LOAN_MINE, Message.of("history", m == 1)), rows -> {
            model.setRows(rows);
            table.setEmptyText(switch (m) {
                case 2 -> "Asnjë huazim i hapur në sistem.";
                case 1 -> "Nuk keni huazuar ende asnjë pajisje.";
                default -> "Nuk keni pajisje të huazuara tani.";
            });
            updateButtons();
        });
    }

    private void updateButtons() {
        Message l = Gui.selected(table);
        returnBtn.setEnabled(l != null && !"RETURNED".equals(l.getString("status")));
    }

    private void returnLoan() {
        Message l = Gui.selected(table);
        if (l == null) {
            return;
        }
        Map<String, String> v = new FormDialog(this, "Kthe pajisjen",
                l.getString("type") + " · njësia " + l.getString("inventoryCode"))
                .choice("condition", "Në çfarë gjendje është?", "GOOD", new String[]{"GOOD", "FAIR", "DAMAGED"},
                        new String[]{"E mirë – funksionon normalisht", "Mesatare – shenja përdorimi", "E dëmtuar – ka problem"},
                        "Nëse zgjidhni \"E dëmtuar\", hapet automatikisht raport dëmtimi dhe mirëmbajtje.")
                .area("notes", "Shënime (opsionale)", "", "P.sh. përshkrimi i dëmtimit")
                .validate(m -> "DAMAGED".equals(m.get("condition")) && m.get("notes").isBlank()
                        ? "Përshkruani shkurt dëmtimin te \"Shënime\"." : null)
                .open("Regjistro kthimin");
        if (v == null) {
            return;
        }
        f.run("Po regjistrohet kthimi…", () -> f.client.callObject(Protocol.LOAN_RETURN, Message.of("loanId", l.get("id"),
                "condition", v.get("condition"), "notes", Gui.nullIfBlank(v.get("notes")))), r -> {
            StringBuilder sb = new StringBuilder("<b>Pajisja " + r.getString("inventoryCode") + " u kthye.</b>");
            if (r.getBoolean("late", false)) {
                sb.append("<br>Kthim me vonesë: ").append(r.get("lateMinutes")).append(" minuta.");
            }
            if (r.has("damageReportId")) {
                sb.append("<br>U hap raport dëmtimi dhe njësia shkoi në mirëmbajtje.");
            }
            if (r.getBoolean("late", false) || r.has("damageReportId")) {
                f.warn(sb.toString());
            } else {
                f.info(sb.append("<br>Faleminderit!").toString());
            }
            refresh();
        });
    }
}
