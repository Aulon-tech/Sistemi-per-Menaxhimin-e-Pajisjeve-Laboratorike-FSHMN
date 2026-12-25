package fshmn.lab.client.gui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Zgjedhës intervali pa shkrim manual të datave: dita (14 ditët e ardhshme), ora e fillimit dhe kohëzgjatja.
 * Poshtë tregohet përmbledhja ("nesër, 10:00 → 12:00").
 */
final class IntervalPicker extends JPanel {
    private record Duration(int minutes, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final JComboBox<LocalDate> day = new JComboBox<>();
    private final JComboBox<LocalTime> time = new JComboBox<>();
    private final JComboBox<Duration> duration = new JComboBox<>();
    private final JLabel summary = Gui.muted(" ");
    private final List<Runnable> listeners = new ArrayList<>();

    IntervalPicker(int maxHours) {
        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 14; i++) {
            day.addItem(today.plusDays(i));
        }
        day.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                LocalDate d = (LocalDate) v;
                String text = d == null ? "" : d.equals(today) ? "Sot (" + Gui.dayName(d) + ")"
                        : d.equals(today.plusDays(1)) ? "Nesër (" + Gui.dayName(d) + ")" : capital(Gui.dayName(d));
                super.getListCellRendererComponent(l, text, i, s, f);
                setBorder(Theme.pad(4, 8));
                return this;
            }
        });
        for (int m = 7 * 60; m <= 21 * 60; m += 30) {
            time.addItem(LocalTime.of(m / 60, m % 60));
        }
        int[][] options = {{60, 0}, {120, 0}, {180, 0}, {240, 0}, {360, 0}, {480, 0}, {1440, 1}, {2880, 2}, {4320, 3}};
        for (int[] o : options) {
            if (o[0] <= maxHours * 60) {
                duration.addItem(new Duration(o[0], o[1] > 0 ? o[1] + " ditë" : (o[0] / 60) + " orë"));
            }
        }
        if (duration.getItemCount() == 0) {
            duration.addItem(new Duration(maxHours * 60, maxHours + " orë"));
        }

        // vlerat fillestare: nesër në 10:00 për 2 orë
        day.setSelectedIndex(1);
        time.setSelectedItem(LocalTime.of(10, 0));
        duration.setSelectedIndex(Math.min(1, duration.getItemCount() - 1));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        day.setPreferredSize(new Dimension(200, 34));
        time.setPreferredSize(new Dimension(84, 34));
        duration.setPreferredSize(new Dimension(92, 34));
        row.add(day);
        row.add(Box.createHorizontalStrut(8));
        row.add(Gui.muted("ora "));
        row.add(time);
        row.add(Box.createHorizontalStrut(8));
        row.add(Gui.muted("për "));
        row.add(duration);
        row.setAlignmentX(LEFT_ALIGNMENT);
        summary.setAlignmentX(LEFT_ALIGNMENT);
        summary.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        add(row);
        add(summary);

        day.addActionListener(e -> changed());
        time.addActionListener(e -> changed());
        duration.addActionListener(e -> changed());
        changed();
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    LocalDateTime start() {
        return ((LocalDate) day.getSelectedItem()).atTime((LocalTime) time.getSelectedItem());
    }

    LocalDateTime end() {
        return start().plusMinutes(((Duration) duration.getSelectedItem()).minutes());
    }

    boolean inPast() {
        return start().isBefore(LocalDateTime.now());
    }

    void onChange(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        if (day.getSelectedItem() == null || time.getSelectedItem() == null || duration.getSelectedItem() == null) {
            return;
        }
        if (inPast()) {
            summary.setForeground(Theme.DANGER);
            summary.setText("Kjo orë ka kaluar – zgjidhni një orë më vonë.");
        } else {
            summary.setForeground(Theme.MUTED);
            summary.setText("Nga " + Gui.when(start()) + "  →  deri " + Gui.when(end()));
        }
        listeners.forEach(Runnable::run);
    }
}
