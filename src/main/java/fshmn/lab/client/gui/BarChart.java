package fshmn.lab.client.gui;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * Grafik me shirita horizontalë: një rresht për pajisje/përdorues, me vlerën në fund të shiritit. Me më shumë se
 * një seri, segmentet renditen njëri pas tjetrit dhe sipër shfaqet legjenda. Miu mbi rresht tregon detajet.
 */
final class BarChart extends JComponent {
    record Row(String label, double... values) {
        double total() {
            double t = 0;
            for (double v : values) {
                t += v;
            }
            return t;
        }
    }

    private static final int ROW_H = 26;
    private static final int BAR_H = 12;
    private static final int LEGEND_H = 24;

    private final List<Row> rows;
    private final String[] series;
    private final Color[] colors;
    private final String unit;
    private final double max;

    BarChart(List<Row> rows, String[] series, Color[] colors, String unit) {
        this.rows = rows;
        this.series = series;
        this.colors = colors;
        this.unit = unit;
        this.max = Math.max(1e-9, rows.stream().mapToDouble(Row::total).max().orElse(1));
        setPreferredSize(new Dimension(400, top() + rows.size() * ROW_H));
        setToolTipText("");
    }

    private int top() {
        return series.length > 1 ? LEGEND_H : 0;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(Theme.SMALL);
        FontMetrics fm = g2.getFontMetrics();
        if (series.length > 1) {
            int x = 0;
            for (int i = 0; i < series.length; i++) {
                g2.setColor(colors[i]);
                g2.fillRoundRect(x, 4, 10, 10, 4, 4);
                g2.setColor(Theme.MUTED);
                g2.drawString(series[i], x + 15, 13);
                x += 15 + fm.stringWidth(series[i]) + 18;
            }
        }
        int labelW = 0;
        for (Row r : rows) {
            labelW = Math.max(labelW, fm.stringWidth(r.label()));
        }
        labelW = Math.min(labelW, 260) + 12;
        int barW = Math.max(20, getWidth() - labelW - 80);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int y = top() + i * ROW_H;
            int base = y + (ROW_H + fm.getAscent() - fm.getDescent()) / 2;
            g2.setColor(Theme.TEXT);
            g2.drawString(clip(r.label(), fm, labelW - 12), 0, base);
            int x = labelW;
            for (int s = 0; s < r.values().length; s++) {
                if (r.values()[s] <= 0) {
                    continue;
                }
                int w = Math.max(3, (int) Math.round(r.values()[s] / max * barW));
                g2.setColor(colors[s]);
                g2.fillRoundRect(x, y + (ROW_H - BAR_H) / 2, w, BAR_H, 6, 6);
                x += w + 2; // hapësirë 2 px mes segmenteve
            }
            g2.setColor(Theme.MUTED);
            g2.drawString(Gui.num(r.total()) + unit, x + 6, base);
        }
        g2.dispose();
    }

    private static String clip(String s, FontMetrics fm, int width) {
        if (fm.stringWidth(s) <= width) {
            return s;
        }
        int n = s.length();
        while (n > 1 && fm.stringWidth(s.substring(0, n) + "…") > width) {
            n--;
        }
        return s.substring(0, n) + "…";
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        int i = Math.floorDiv(e.getY() - top(), ROW_H);
        if (i < 0 || i >= rows.size()) {
            return null;
        }
        Row r = rows.get(i);
        StringBuilder sb = new StringBuilder(r.label());
        for (int s = 0; s < r.values().length; s++) {
            sb.append("  ·  ").append(series[s]).append(": ").append(Gui.num(r.values()[s])).append(unit);
        }
        return sb.toString();
    }
}
