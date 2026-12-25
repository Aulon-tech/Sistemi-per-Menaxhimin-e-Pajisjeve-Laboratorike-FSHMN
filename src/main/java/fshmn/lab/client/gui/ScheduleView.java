package fshmn.lab.client.gui;

import fshmn.lab.common.Message;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Orari vizual i 7 ditëve: një rresht për çdo njësi, një kolonë për çdo ditë. Blloqet me ngjyrë janë intervale të
 * zëna; hapësira bosh është e lirë. Dy blloqe në të njëjtin rresht nuk mbivendosen kurrë (e garanton serveri).
 */
final class ScheduleView extends JComponent {
    private static final int DAYS = 7;
    private static final int LABEL_W = 170;
    private static final int HEAD_H = 34;
    private static final int ROW_H = 34;
    private static final int LEGEND_H = 30;
    private static final Color OTHER = new Color(0x94A3B8);

    private final List<Message> units;
    private final List<Message> busy;
    private final String me;
    private final LocalDate from = LocalDate.now();

    ScheduleView(List<Message> units, List<Message> busy, String me) {
        this.units = units;
        this.busy = busy;
        this.me = me;
        setPreferredSize(new Dimension(840, HEAD_H + units.size() * ROW_H + LEGEND_H));
        setToolTipText("");
    }

    private Rectangle block(Message r) {
        int row = -1;
        for (int i = 0; i < units.size(); i++) {
            if (units.get(i).getString("inventoryCode").equals(r.getString("inventoryCode"))) {
                row = i;
            }
        }
        if (row < 0) {
            return null;
        }
        int x1 = x(LocalDateTime.parse(r.getString("start")));
        int x2 = x(LocalDateTime.parse(r.getString("end")));
        return x2 <= x1 ? null : new Rectangle(x1, HEAD_H + row * ROW_H + 7, Math.max(4, x2 - x1 - 1), ROW_H - 14);
    }

    private int x(LocalDateTime t) {
        double part = Duration.between(from.atStartOfDay(), t).toMinutes() / (DAYS * 1440.0);
        return LABEL_W + (int) Math.round(Math.max(0, Math.min(1, part)) * (getWidth() - LABEL_W - 1));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(Theme.SMALL);
        FontMetrics fm = g2.getFontMetrics();
        int bottom = HEAD_H + units.size() * ROW_H;
        for (int d = 0; d <= DAYS; d++) {
            LocalDate day = from.plusDays(d);
            int x = x(day.atStartOfDay());
            g2.setColor(Theme.BORDER);
            g2.drawLine(x, HEAD_H - 6, x, bottom);
            if (d < DAYS) {
                g2.setColor(d == 0 ? Theme.PRIMARY : Theme.MUTED);
                g2.drawString(d == 0 ? "Sot" : Gui.dayShort(day), x + 6, 20);
            }
        }
        for (int i = 0; i < units.size(); i++) {
            Message u = units.get(i);
            int y = HEAD_H + i * ROW_H;
            g2.setColor(Theme.BORDER);
            g2.drawLine(0, y, getWidth(), y);
            g2.setColor(Theme.TEXT);
            g2.setFont(Theme.BODY_BOLD);
            g2.drawString(u.getString("inventoryCode"), 2, y + 22);
            int w = g2.getFontMetrics().stringWidth(u.getString("inventoryCode"));
            g2.setFont(Theme.SMALL);
            if ("MAINTENANCE".equals(u.getString("status"))) {
                g2.setColor(Theme.WARNING);
                g2.drawString("riparim", w + 10, y + 22);
            }
        }
        g2.setColor(Theme.BORDER);
        g2.drawLine(0, bottom, getWidth(), bottom);
        for (Message r : busy) {
            Rectangle b = block(r);
            if (b != null) {
                g2.setColor(mine(r) ? Theme.PRIMARY : OTHER);
                g2.fillRoundRect(b.x, b.y, b.width, b.height, 6, 6);
            }
        }
        int now = x(LocalDateTime.now());
        g2.setColor(Theme.DANGER);
        g2.drawLine(now, HEAD_H - 6, now, bottom);

        int x = LABEL_W, y = bottom + 12;
        x = legend(g2, fm, x, y, Theme.PRIMARY, "Rezervimi juaj");
        x = legend(g2, fm, x, y, OTHER, "E zënë nga të tjerët");
        g2.setColor(Theme.DANGER);
        g2.drawLine(x + 5, y, x + 5, y + 11);
        g2.setColor(Theme.MUTED);
        g2.drawString("Tani", x + 16, y + 10);
        g2.dispose();
    }

    private static int legend(Graphics2D g2, FontMetrics fm, int x, int y, Color c, String text) {
        g2.setColor(c);
        g2.fillRoundRect(x, y, 11, 11, 4, 4);
        g2.setColor(Theme.MUTED);
        g2.drawString(text, x + 16, y + 10);
        return x + 16 + fm.stringWidth(text) + 20;
    }

    private boolean mine(Message r) {
        return me.equals(r.getString("username"));
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        for (Message r : busy) {
            Rectangle b = block(r);
            if (b != null && b.contains(e.getPoint())) {
                return r.getString("inventoryCode") + "  ·  " + Gui.whenIso(r.get("start")) + " → "
                        + Gui.whenIso(r.get("end")) + "  ·  " + (mine(r) ? "ju" : r.getString("username"));
            }
        }
        return null;
    }
}
