package fshmn.lab.client.gui;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BorderLayout;

import static fshmn.lab.client.gui.MessageTableModel.date;
import static fshmn.lab.client.gui.MessageTableModel.id;
import static fshmn.lab.client.gui.MessageTableModel.strong;
import static fshmn.lab.client.gui.MessageTableModel.tag;
import static fshmn.lab.client.gui.MessageTableModel.text;

/** Rezervimet e përdoruesit: marrja e pajisjes (huazimi) dhe anulimi. */
final class ReservationsPanel extends JPanel implements MainFrame.Refreshable {
    private final MainFrame f;
    private final MessageTableModel model = new MessageTableModel(
            id("id"), text("username", "Përdoruesi", 90), strong("type", "Pajisja"), text("inventoryCode", "Njësia", 115), date("start", "Nga"),
            date("end", "Deri"), tag("status", "Statusi"), text("purpose", "Qëllimi", 150));
    private final Gui.Table table = Gui.table(model,
            "Nuk keni rezervime aktive.\nShkoni te \"Katalogu\", zgjidhni një pajisje dhe shtypni \"Rezervo\".");
    private final Gui.Btn checkoutBtn;
    private final Gui.Btn cancelBtn = Gui.secondary("Anulo rezervimin", this::cancel);
    private int mode; // 0 = aktive, 1 = historiku, 2 = të gjithë përdoruesit, 3 = të gjithë me historik (stafi)

    ReservationsPanel(MainFrame f) {
        super(new BorderLayout());
        this.f = f;
        setOpaque(false);
        mode = f.staff ? 2 : 0;
        checkoutBtn = Gui.primary(f.staff ? "Dorëzo pajisjen" : "Merr pajisjen", this::checkout);

        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        JPanel tools = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        tools.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        tools.add(f.staff
                ? Gui.segmented(i -> {
                    mode = new int[]{2, 3, 0}[i];
                    refresh();
                }, "Të gjithë përdoruesit", "Me historik", "Të miat")
                : Gui.segmented(i -> {
                    mode = i;
                    refresh();
                }, "Aktive", "Me historik"), BorderLayout.WEST);
        tools.add(Gui.rowRight(Gui.ghost("Rifresko", this::refresh)), BorderLayout.EAST);
        body.add(tools, BorderLayout.NORTH);
        body.add(Gui.scroll(table), BorderLayout.CENTER);
        JPanel actions = Gui.row(checkoutBtn, javax.swing.Box.createHorizontalStrut(8), cancelBtn,
                Gui.muted("   Pajisja merret nga 15 min para fillimit · pa marrje brenda 30 min, rezervimi skadon."));
        actions.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        ((java.awt.FlowLayout) actions.getLayout()).setHgap(0);
        body.add(actions, BorderLayout.SOUTH);

        add(Gui.page(Gui.pageHeader(f.staff ? "Rezervimet" : "Rezervimet e mia",
                f.staff ? "Shihni kush vjen për pajisje dhe regjistroni dorëzimin."
                        : "Kur të vini në laborator, zgjidhni rezervimin dhe shtypni \"Merr pajisjen\"."), body));
        if (!f.staff) {
            table.removeColumn(table.getColumn("Përdoruesi")); // studenti sheh vetëm të vetat
        }
        Gui.onSelect(table, this::updateButtons);
        Gui.onDoubleClick(table, () -> {
            if (checkoutBtn.isEnabled()) {
                checkout();
            }
        });
        updateButtons();
    }

    @Override
    public void refresh() {
        int m = mode;
        boolean h = m == 1 || m == 3;
        f.run("Po ngarkohen rezervimet…", () -> f.client.callList(m >= 2 ? Protocol.RESERVATION_ALL : Protocol.RESERVATION_MINE,
                Message.of("history", h)), rows -> {
            model.setRows(rows);
            table.setEmptyText(m >= 2 ? "Asnjë rezervim në sistem." : h ? "Nuk keni bërë ende asnjë rezervim."
                    : "Nuk keni rezervime aktive.\nShkoni te \"Katalogu\", zgjidhni një pajisje dhe shtypni \"Rezervo\".");
            updateButtons();
        });
    }

    private void updateButtons() {
        Message r = Gui.selected(table);
        boolean active = r != null && "ACTIVE".equals(r.getString("status"));
        checkoutBtn.setEnabled(active);
        cancelBtn.setEnabled(active);
    }

    private void cancel() {
        Message r = Gui.selected(table);
        if (r == null || !f.confirm("Anulo rezervimin?", "<b>" + r.getString("type") + "</b><br>"
                + Gui.whenIso(r.get("start")) + " → " + Gui.whenIso(r.get("end"))
                + "<br><br>Njësia lirohet për përdoruesit e tjerë.", "Po, anuloje", true)) {
            return;
        }
        f.run("Po anulohet…", () -> f.client.callObject(Protocol.RESERVATION_CANCEL,
                Message.of("reservationId", r.get("id"))), x -> {
            f.info("Rezervimi për <b>" + r.getString("type") + "</b> u anulua.");
            refresh();
        });
    }

    private void checkout() {
        Message r = Gui.selected(table);
        if (r == null) {
            return;
        }
        f.run("Po regjistrohet huazimi…", () -> f.client.callObject(Protocol.LOAN_CHECKOUT,
                Message.of("reservationId", r.get("id"))), l -> {
            f.info("<b>Huazimi u regjistrua.</b><br>Njësia: <b>" + l.getString("inventoryCode")
                    + "</b>.<br>Afati i kthimit: " + Gui.whenIso(l.get("dueAt")));
            refresh();
        });
    }
}
