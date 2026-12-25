package fshmn.lab.client.gui;

import fshmn.lab.client.LabApi;
import fshmn.lab.client.RmiLabClient;
import fshmn.lab.rmi.LabRemote;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.concurrent.ExecutionException;

/**
 * Klienti grafik (Java Swing). Lidhet me serverin me <b>Java RMI</b> dhe merr njoftime live me RMI callback.
 *
 * <pre>
 * java -cp out/main fshmn.lab.client.gui.LabGuiClient [host] [port]
 * </pre>
 */
public final class LabGuiClient {
    private LabGuiClient() {
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : LabRemote.DEFAULT_PORT;
        System.setProperty("awt.useSystemAAFontSettings", "on");
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            showLogin(host, port);
        });
    }

    /** Dritarja e hyrjes: lidhja me serverin dhe identifikimi bëhen në sfond (SwingWorker). */
    static void showLogin(String host, int port) {
        JFrame frame = new JFrame("Hyrja – Pajisjet Laboratorike FSHMN");

        // ---- majtas: paneli i markës
        JPanel brand = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setPaint(new GradientPaint(0, 0, new Color(0x1D4ED8), getWidth(), getHeight(), new Color(0x0F172A)));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        brand.setLayout(new BoxLayout(brand, BoxLayout.Y_AXIS));
        brand.setBorder(BorderFactory.createEmptyBorder(48, 40, 40, 40));
        brand.setPreferredSize(new Dimension(360, 10));
        brand.add(Gui.label("FSHMN Lab", Theme.font(java.awt.Font.BOLD, 28), Color.WHITE));
        brand.add(Box.createVerticalStrut(6));
        brand.add(Gui.label("<html>Sistemi për menaxhimin e<br>pajisjeve laboratorike</html>", Theme.font(java.awt.Font.PLAIN, 15),
                new Color(0xBFD3FE)));
        brand.add(Box.createVerticalStrut(36));
        for (String[] b : new String[][]{
                {"Gjeni pajisjen", "Shihni menjëherë sa njësi janë në raft."},
                {"Rezervoni në sekonda", "Zgjidhni ditën dhe orën, pa konflikte."},
                {"Merrni dhe ktheni", "Ndiqni huazimet, afatet dhe mirëmbajtjen."}}) {
            brand.add(Gui.label("●  " + b[0], Theme.BODY_BOLD, Color.WHITE));
            brand.add(Box.createVerticalStrut(2));
            JLabel d = Gui.label("     " + b[1], Theme.SMALL, new Color(0xBFD3FE));
            brand.add(d);
            brand.add(Box.createVerticalStrut(16));
        }
        brand.add(Box.createVerticalGlue());
        brand.add(Gui.label("Fakulteti i Shkencave Matematike-Natyrore", Theme.SMALL, new Color(0x93C5FD)));

        // ---- djathtas: formulari
        Gui.HintField userField = new Gui.HintField("p.sh. student1", 20);
        JPasswordField passField = new JPasswordField(20);
        passField.setBorder(Theme.inputBorder());
        Gui.HintField hostField = new Gui.HintField("localhost", 14);
        hostField.setText(host);
        Gui.HintField portField = new Gui.HintField(String.valueOf(LabRemote.DEFAULT_PORT), 6);
        portField.setText(String.valueOf(port));
        JLabel error = Gui.label(" ", Theme.BODY_BOLD, Theme.DANGER);
        Gui.Btn login = Gui.primary("Hyr", null);
        login.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        login.setPreferredSize(new Dimension(320, 40));

        JPanel serverBox = new JPanel(new GridLayout(1, 2, 8, 0));
        serverBox.setOpaque(false);
        serverBox.add(labeled("Serveri", hostField));
        serverBox.add(labeled("Porta", portField));
        serverBox.setVisible(false);
        JLabel serverToggle = Gui.label("Serveri: " + host + ":" + port + "  ·  Ndrysho", Theme.SMALL, Theme.PRIMARY);
        serverToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        serverToggle.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                serverBox.setVisible(!serverBox.isVisible());
                serverToggle.setText(serverBox.isVisible() ? "Fshih cilësimet e serverit"
                        : "Serveri: " + hostField.getText() + ":" + portField.getText() + "  ·  Ndrysho");
                frame.revalidate();
            }
        });

        JPanel demo = Gui.row();
        ((java.awt.FlowLayout) demo.getLayout()).setHgap(0);
        demo.add(Gui.muted("Llogari demo:  "));
        String[][] accounts = {{"student1", "student123"}, {"teknik", "teknik123"}, {"admin", "admin123"}};
        for (String[] acc : accounts) {
            JLabel chip = Gui.pill(new Theme.Tag(acc[0], Theme.PRIMARY, Theme.PRIMARY_SOFT));
            chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            chip.setToolTipText("Plotëso " + acc[0] + " / " + acc[1]);
            chip.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    userField.setText(acc[0]);
                    passField.setText(acc[1]);
                    error.setText(" ");
                    login.requestFocusInWindow();
                }
            });
            demo.add(chip);
            demo.add(Box.createHorizontalStrut(6));
        }

        JPanel form = new JPanel();
        form.setBackground(Theme.SURFACE);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(52, 48, 36, 48));
        form.add(Gui.label("Mirë se vini", Theme.H1, Theme.TEXT));
        form.add(Box.createVerticalStrut(4));
        form.add(Gui.muted("Hyni me llogarinë tuaj për të vazhduar."));
        form.add(Box.createVerticalStrut(28));
        form.add(labeled("Përdoruesi", userField));
        form.add(Box.createVerticalStrut(14));
        form.add(labeled("Fjalëkalimi", passField));
        form.add(Box.createVerticalStrut(10));
        form.add(serverBox);
        form.add(Box.createVerticalStrut(6));
        form.add(error);
        form.add(Box.createVerticalStrut(10));
        form.add(login);
        form.add(Box.createVerticalStrut(14));
        form.add(serverToggle);
        form.add(Box.createVerticalGlue());
        form.add(demo);
        for (Component c : form.getComponents()) {
            ((JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        Runnable doLogin = () -> {
            String h = hostField.getText().trim();
            String u = userField.getText().trim();
            String p = new String(passField.getPassword());
            if (u.isEmpty() || p.isEmpty()) {
                error.setText(u.isEmpty() ? "Shkruani emrin e përdoruesit." : "Shkruani fjalëkalimin.");
                (u.isEmpty() ? userField : passField).requestFocusInWindow();
                return;
            }
            int pt;
            try {
                pt = Integer.parseInt(portField.getText().trim());
            } catch (NumberFormatException e) {
                serverBox.setVisible(true);
                error.setText("Porta duhet të jetë numër.");
                return;
            }
            login.setEnabled(false);
            login.setText("Po lidhet…");
            error.setText(" ");
            frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<Object[], Void>() {
                @Override
                protected Object[] doInBackground() throws Exception {
                    LabApi client = new RmiLabClient(h, pt);
                    try {
                        Message user = client.login(u, p);
                        return new Object[]{client, user};
                    } catch (IOException | RuntimeException e) {
                        client.close();
                        throw e;
                    }
                }

                @Override
                protected void done() {
                    login.setEnabled(true);
                    login.setText("Hyr");
                    frame.setCursor(Cursor.getDefaultCursor());
                    try {
                        Object[] r = get();
                        frame.dispose();
                        new MainFrame((LabApi) r[0], (Message) r[1], h, pt).setVisible(true);
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause();
                        if (cause instanceof LabException le) {
                            error.setText("<html>" + le.getMessage() + "</html>");
                        } else {
                            serverBox.setVisible(true);
                            error.setText("<html>Serveri " + h + ":" + pt + " nuk përgjigjet. A është ndezur?</html>");
                        }
                        passField.setText("");
                        passField.requestFocusInWindow();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }.execute();
        };
        login.addActionListener(e -> doLogin.run());
        passField.addActionListener(e -> doLogin.run());
        userField.addActionListener(e -> passField.requestFocusInWindow());

        JPanel root = new JPanel(new BorderLayout());
        root.add(brand, BorderLayout.WEST);
        root.add(form, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(880, 590);
        frame.setResizable(false);
        frame.setLocationRelativeTo(null);
        frame.getRootPane().setDefaultButton(login);
        frame.setVisible(true);
        userField.requestFocusInWindow();
    }

    private static JComponent labeled(String label, JComponent field) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JLabel l = Gui.label(label, Theme.BODY_BOLD, Theme.TEXT);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        field.setPreferredSize(new Dimension(200, 38));
        p.add(l);
        p.add(Box.createVerticalStrut(5));
        p.add(field);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        return p;
    }
}
