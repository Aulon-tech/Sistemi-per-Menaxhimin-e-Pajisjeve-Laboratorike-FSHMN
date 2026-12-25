package fshmn.lab.client.gui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Dialog formulari i pastër: titull, përshkrim i shkurtër, fusha me etiketë sipër dhe ndihmë poshtë,
 * kontroll i fushave të detyrueshme para dërgimit (gabimet shfaqen brenda dialogut, jo në dritare të reja).
 */
final class FormDialog {
    private final JDialog dialog;
    private final JPanel fields = new JPanel();
    private final Map<String, Supplier<String>> getters = new LinkedHashMap<>();
    private final Map<String, String> required = new LinkedHashMap<>();
    private final List<Function<Map<String, String>, String>> validators = new ArrayList<>();
    private final JLabel error = Gui.label(" ", Theme.BODY_BOLD, Theme.DANGER);
    private Map<String, String> result;
    private JComponent firstInput;

    FormDialog(Component parent, String title, String subtitle) {
        Window w = parent instanceof Window win ? win : (parent == null ? null : SwingUtilities.getWindowAncestor(parent));
        dialog = new JDialog(w, title, JDialog.ModalityType.APPLICATION_MODAL);
        fields.setOpaque(false);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));

        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.add(Gui.label(title, Theme.H2, Theme.TEXT));
        if (subtitle != null) {
            head.add(Box.createVerticalStrut(4));
            head.add(Gui.label(subtitle, Theme.BODY, Theme.MUTED));
        }
        head.setBorder(BorderFactory.createEmptyBorder(0, 0, 14, 0));

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.SURFACE);
        root.setBorder(BorderFactory.createEmptyBorder(20, 24, 18, 24));
        root.add(head, BorderLayout.NORTH);
        root.add(fields, BorderLayout.CENTER);
        dialog.setContentPane(root);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    // ------------------------------------------------------------------ fushat

    private void add(String label, JComponent input, String hint) {
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (label != null) {
            JLabel l = Gui.label(label, Theme.BODY_BOLD, Theme.TEXT);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            box.add(l);
            box.add(Box.createVerticalStrut(5));
        }
        input.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (!(input instanceof JScrollPane) && !(input instanceof JPanel)) {
            input.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            input.setPreferredSize(new Dimension(380, 34));
        }
        box.add(input);
        if (hint != null) {
            box.add(Box.createVerticalStrut(4));
            JLabel h = Gui.muted(hint);
            h.setAlignmentX(Component.LEFT_ALIGNMENT);
            box.add(h);
        }
        box.add(Box.createVerticalStrut(14));
        fields.add(box);
        if (firstInput == null && !(input instanceof JPanel)) {
            firstInput = input instanceof JScrollPane sp ? (JComponent) sp.getViewport().getView() : input;
        }
    }

    private boolean infoOnly;

    FormDialog text(String key, String label, String def, String hint) {
        Gui.HintField f = new Gui.HintField(null, 24);
        f.setText(def == null ? "" : def);
        f.addActionListener(e -> submit());
        getters.put(key, () -> f.getText().trim());
        add(label, f, hint);
        return this;
    }

    FormDialog area(String key, String label, String def, String hint) {
        JTextArea a = new JTextArea(def == null ? "" : def, 3, 30);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(Theme.BODY);
        a.setBorder(Theme.pad(6, 8));
        JScrollPane sp = new JScrollPane(a);
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        sp.setPreferredSize(new Dimension(380, 76));
        sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
        getters.put(key, () -> a.getText().trim());
        add(label, sp, hint);
        return this;
    }

    FormDialog password(String key, String label, String hint) {
        JPasswordField p = new JPasswordField(24);
        p.setBorder(Theme.inputBorder());
        p.addActionListener(e -> submit());
        getters.put(key, () -> new String(p.getPassword()));
        add(label, p, hint);
        return this;
    }

    /** Listë zgjedhjesh; vlerat teknike (p.sh. HIGH) shfaqen në shqip (p.sh. "E lartë"). */
    FormDialog choice(String key, String label, String def, String... values) {
        return choice(key, label, def, values, null, null);
    }

    FormDialog choice(String key, String label, String def, String[] values, String[] labels, String hint) {
        JComboBox<String> cb = new JComboBox<>(values);
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object v, int i, boolean sel, boolean focus) {
                String text = v == null ? "" : v.toString();
                if (labels != null) {
                    for (int k = 0; k < values.length; k++) {
                        if (values[k].equals(text)) {
                            text = labels[k];
                        }
                    }
                } else {
                    text = Theme.label(text);
                }
                super.getListCellRendererComponent(list, text, i, sel, focus);
                setBorder(Theme.pad(4, 8));
                return this;
            }
        });
        if (def != null) {
            cb.setSelectedItem(def);
        }
        getters.put(key, () -> (String) cb.getSelectedItem());
        add(label, cb, hint);
        return this;
    }

    FormDialog number(String key, String label, int def, int min, int max, String hint) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(def, min, max, 1));
        getters.put(key, () -> String.valueOf(s.getValue()));
        add(label, s, hint);
        return this;
    }

    /** Komponent i personalizuar (p.sh. zgjedhësi i intervalit), me vlerë nga një Supplier. */
    FormDialog component(String key, String label, JComponent comp, Supplier<String> value, String hint) {
        if (key != null) {
            getters.put(key, value);
        }
        add(label, comp, hint);
        return this;
    }

    /** Shënim informues (kuti me sfond të butë). */
    FormDialog note(String text, Theme.Tag style) {
        JLabel l = new JLabel("<html><div style='width:330px'>" + text + "</div></html>");
        l.setFont(Theme.SMALL);
        l.setForeground(style.fg());
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(style.bg());
        p.setBorder(Theme.pad(9, 12));
        p.add(l);
        add(null, p, null);
        return this;
    }

    FormDialog require(String key, String message) {
        required.put(key, message);
        return this;
    }

    FormDialog validate(Function<Map<String, String>, String> validator) {
        validators.add(validator);
        return this;
    }

    // ------------------------------------------------------------------ hapja

    Map<String, String> open(String okText) {
        return open(okText, false);
    }

    /** Njoftim me një buton të vetëm (s'ka çfarë të anulohet). */
    void openInfo(String okText) {
        infoOnly = true;
        open(okText, false);
    }

    /** Shfaq dialogun; kthen vlerat ose null nëse përdoruesi anulon. */
    Map<String, String> open(String okText, boolean danger) {
        error.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(error, BorderLayout.NORTH);
        Gui.Btn ok = danger ? Gui.danger(okText, this::submit) : Gui.primary(okText, this::submit);
        south.add(infoOnly ? Gui.rowRight(ok) : Gui.rowRight(Gui.secondary("Anulo", dialog::dispose), ok), BorderLayout.SOUTH);
        ((JPanel) dialog.getContentPane()).add(south, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(460, dialog.getHeight()));
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(dialog.getOwner());
        if (firstInput != null) {
            SwingUtilities.invokeLater(firstInput::requestFocusInWindow);
        }
        dialog.setVisible(true);
        return result;
    }

    private void submit() {
        Map<String, String> v = new LinkedHashMap<>();
        getters.forEach((k, g) -> v.put(k, g.get()));
        for (Map.Entry<String, String> r : required.entrySet()) {
            String val = v.get(r.getKey());
            if (val == null || val.isBlank()) {
                error.setText(r.getValue());
                return;
            }
        }
        for (Function<Map<String, String>, String> fn : validators) {
            String msg = fn.apply(v);
            if (msg != null) {
                error.setText(msg);
                return;
            }
        }
        result = v;
        dialog.dispose();
    }
}
