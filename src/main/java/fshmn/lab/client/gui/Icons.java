package fshmn.lab.client.gui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

/** Ikona vektoriale të vizatuara me kod (të qarta në çdo rezolucion, pa skedarë imazhesh). */
final class Icons {
    private Icons() {
    }

    enum Shape { HOME, GRID, CALENDAR, SWAP, WRENCH, CHART, SHIELD, BOLT }

    static Icon of(Shape shape, int size, Color color) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                double s = size / 20.0;
                g2.scale(s, s);
                g2.setColor(c != null && c.getForeground() != null && color == null ? c.getForeground() : color);
                g2.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                draw(g2, shape);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    private static void draw(Graphics2D g, Shape shape) {
        switch (shape) {
            case HOME -> {
                g.draw(new Line2D.Double(3, 9.5, 10, 3.5));
                g.draw(new Line2D.Double(10, 3.5, 17, 9.5));
                g.draw(new RoundRectangle2D.Double(5, 8.5, 10, 8.5, 2, 2));
                g.draw(new Line2D.Double(10, 17, 10, 12.5));
            }
            case GRID -> {
                g.draw(new RoundRectangle2D.Double(3, 3, 6, 6, 2, 2));
                g.draw(new RoundRectangle2D.Double(11, 3, 6, 6, 2, 2));
                g.draw(new RoundRectangle2D.Double(3, 11, 6, 6, 2, 2));
                g.draw(new RoundRectangle2D.Double(11, 11, 6, 6, 2, 2));
            }
            case CALENDAR -> {
                g.draw(new RoundRectangle2D.Double(3, 4.5, 14, 12.5, 3, 3));
                g.draw(new Line2D.Double(3, 8.5, 17, 8.5));
                g.draw(new Line2D.Double(7, 2.8, 7, 5.5));
                g.draw(new Line2D.Double(13, 2.8, 13, 5.5));
                g.fillOval(6, 11, 2, 2);
                g.fillOval(9, 11, 2, 2);
                g.fillOval(12, 11, 2, 2);
            }
            case SWAP -> {
                g.draw(new Line2D.Double(4, 7, 16, 7));
                g.draw(new Line2D.Double(13, 4, 16, 7));
                g.draw(new Line2D.Double(13, 10, 16, 7));
                g.draw(new Line2D.Double(16, 13.5, 4, 13.5));
                g.draw(new Line2D.Double(7, 10.5, 4, 13.5));
                g.draw(new Line2D.Double(7, 16.5, 4, 13.5));
            }
            case WRENCH -> {
                g.draw(new Arc2D.Double(10, 2.5, 7.5, 7.5, 200, 270, Arc2D.OPEN));
                g.draw(new Line2D.Double(11.5, 8.5, 4, 16));
                g.draw(new Line2D.Double(4, 16, 5.5, 17.5));
                g.draw(new Line2D.Double(5.5, 17.5, 13, 10));
            }
            case CHART -> {
                g.draw(new Line2D.Double(3, 17, 17, 17));
                g.draw(new RoundRectangle2D.Double(4.5, 10, 3, 7, 1, 1));
                g.draw(new RoundRectangle2D.Double(8.5, 5, 3, 12, 1, 1));
                g.draw(new RoundRectangle2D.Double(12.5, 8, 3, 9, 1, 1));
            }
            case SHIELD -> {
                java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                p.moveTo(10, 2.5);
                p.lineTo(16.5, 5);
                p.curveTo(16.5, 11, 14, 15, 10, 17.5);
                p.curveTo(6, 15, 3.5, 11, 3.5, 5);
                p.closePath();
                g.draw(p);
                g.draw(new Line2D.Double(7, 10, 9.3, 12.3));
                g.draw(new Line2D.Double(9.3, 12.3, 13.3, 8));
            }
            case BOLT -> {
                java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                p.moveTo(11.5, 2.5);
                p.lineTo(4.5, 11.5);
                p.lineTo(10, 11.5);
                p.lineTo(8.5, 17.5);
                p.lineTo(15.5, 8.5);
                p.lineTo(10, 8.5);
                p.closePath();
                g.fill(p);
            }
        }
    }
}
