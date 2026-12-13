package fr.pandoramc.installer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * Point d'entrée de l'installeur PandoraMC.
 *
 * Double-clic : ouvre une fenêtre.
 * Ligne de commande : java -jar PandoraMC-Installer.jar --headless [dossier .minecraft]
 */
public final class Installer {

    public static void main(String[] args) throws Exception {
        List<String> list = Arrays.asList(args);
        if (list.contains("--headless") || GraphicsEnvironment.isHeadless()) {
            runHeadless(list);
        } else {
            SwingUtilities.invokeLater(Installer::showWindow);
        }
    }

    private static void runHeadless(List<String> args) {
        File dir = InstallerCore.defaultMinecraftDir();
        for (String a : args) {
            if (!a.startsWith("--")) dir = new File(a);
        }
        try {
            new InstallerCore().install(dir, args.contains("--skip-neoforge"), System.out::println);
        } catch (Exception e) {
            System.err.println("ERREUR : " + e.getMessage());
            System.exit(1);
        }
    }

    private static void showWindow() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        final InstallerCore core;
        try {
            core = new InstallerCore();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(null, e.getMessage(), "PandoraMC", JOptionPane.ERROR_MESSAGE);
            return;
        }

        JFrame frame = new JFrame("Installeur PandoraMC " + core.modVersion());
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JLabel title = new JLabel("PandoraMC");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 26f));
        JLabel subtitle = new JLabel("Minecraft " + core.minecraftVersion() + " · NeoForge " + core.neoVersion()
                + " · mod " + core.modVersion());

        JTextField dirField = new JTextField(InstallerCore.defaultMinecraftDir().getAbsolutePath());
        JButton browse = new JButton("Changer...");
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(dirField.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                dirField.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });

        JTextArea logArea = new JTextArea(14, 60);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setText("Clique sur Installer. Le launcher Minecraft doit être fermé.\n");

        JProgressBar bar = new JProgressBar(0, 100);
        bar.setStringPainted(true);
        bar.setString("Prêt");
        bar.setPreferredSize(new Dimension(100, 26));
        JLabel stageLabel = new JLabel(" ");

        JButton install = new JButton("Installer");
        install.setFont(install.getFont().deriveFont(Font.BOLD, 16f));
        install.addActionListener(e -> {
            install.setEnabled(false);
            browse.setEnabled(false);
            logArea.setText("");
            final File dir = new File(dirField.getText().trim());
            InstallerCore.Log log = new InstallerCore.Log() {
                @Override
                public void info(String msg) {
                    SwingUtilities.invokeLater(() -> {
                        logArea.append(msg + "\n");
                        logArea.setCaretPosition(logArea.getDocument().getLength());
                    });
                }

                @Override
                public void progress(int percent, String stage) {
                    SwingUtilities.invokeLater(() -> {
                        bar.setValue(percent);
                        bar.setString(percent + " %");
                        stageLabel.setText(stage);
                    });
                }
            };
            Thread worker = new Thread(() -> {
                try {
                    core.install(dir, false, log);
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame,
                            "PandoraMC est installé !\nOuvre le launcher Minecraft, choisis le profil \"PandoraMC\" et clique sur Jouer.",
                            "PandoraMC", JOptionPane.INFORMATION_MESSAGE));
                } catch (Exception ex) {
                    log.info("ERREUR : " + ex.getMessage());
                    SwingUtilities.invokeLater(() -> {
                        bar.setString("Échec");
                        stageLabel.setText("L'installation a échoué. Détails dans la fenêtre ci-dessus.");
                    });
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame, ex.getMessage(),
                            "Erreur d'installation", JOptionPane.ERROR_MESSAGE));
                } finally {
                    SwingUtilities.invokeLater(() -> {
                        install.setEnabled(true);
                        browse.setEnabled(true);
                    });
                }
            }, "pandoramc-install");
            worker.setDaemon(false);
            worker.start();
        });

        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.CENTER);

        JPanel dirPanel = new JPanel(new BorderLayout(6, 0));
        dirPanel.add(new JLabel("Dossier Minecraft :"), BorderLayout.WEST);
        dirPanel.add(dirField, BorderLayout.CENTER);
        dirPanel.add(browse, BorderLayout.EAST);

        JPanel top = new JPanel(new BorderLayout(0, 12));
        top.add(header, BorderLayout.NORTH);
        top.add(dirPanel, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        content.add(top, BorderLayout.NORTH);
        content.add(new JScrollPane(logArea), BorderLayout.CENTER);
        JPanel progressPanel = new JPanel(new BorderLayout(0, 6));
        progressPanel.add(stageLabel, BorderLayout.NORTH);
        progressPanel.add(bar, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(0, 10));
        bottom.add(progressPanel, BorderLayout.NORTH);
        bottom.add(install, BorderLayout.SOUTH);
        content.add(bottom, BorderLayout.SOUTH);

        frame.setContentPane(content);
        frame.setMinimumSize(new Dimension(620, 500));
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }
}
