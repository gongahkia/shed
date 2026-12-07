package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/** A small, theme-aware About window shared by the menu, palette, and commands. */
final class ShedAboutDialog extends JDialog {
    private final Texteditor editor;
    private final BuildInfo buildInfo;

    static void showFor(Texteditor editor) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showFor(editor));
            return;
        }
        for (Window window : editor.getOwnedWindows()) {
            if (window instanceof ShedAboutDialog dialog && dialog.isDisplayable()) {
                dialog.setVisible(true);
                dialog.toFront();
                return;
            }
        }
        new ShedAboutDialog(editor).setVisible(true);
    }

    private ShedAboutDialog(Texteditor editor) {
        super(editor, "About Shed", false);
        this.editor = editor;
        buildInfo = BuildInfo.current();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        var scroll = new JScrollPane(page());
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(scroll, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 550, 376);
        pack();
        setLocationRelativeTo(editor);
    }

    private JPanel page() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBorder(BorderFactory.createEmptyBorder(px(20), px(24), px(12), px(24)));
        page.add(identity());
        page.add(Box.createVerticalStrut(px(24)));
        page.add(details());
        page.add(Box.createVerticalGlue());
        return page;
    }

    private JPanel identity() {
        JPanel identity = new JPanel(new BorderLayout(px(18), 0)) {
            @Override protected void paintComponent(Graphics graphics) {
                var g = (Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(editor.configManager.getRaisedSurfaceColor());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), px(14), px(14));
                    g.setColor(editor.configManager.getSubtleBorderColor());
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, px(14), px(14));
                } finally { g.dispose(); }
            }
        };
        identity.setOpaque(false);
        identity.setBorder(BorderFactory.createEmptyBorder(px(16), px(18), px(16), px(18)));
        JLabel icon = logo();
        if (icon != null) identity.add(icon, BorderLayout.WEST);

        JPanel text = new JPanel(new BorderLayout(0, px(5)));
        text.setOpaque(false);
        JLabel title = new JLabel("Shed");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + px(12)));
        text.add(title, BorderLayout.NORTH);
        String version = buildInfo.version() == null ? editor.VERSION : buildInfo.version();
        JLabel versionLabel = new JLabel("Version " + version);
        versionLabel.putClientProperty("shed.muted", true);
        text.add(versionLabel, BorderLayout.SOUTH);
        var centered = new JPanel(new GridBagLayout());
        centered.setOpaque(false);
        var position = new GridBagConstraints();
        position.weightx = 1;
        position.fill = GridBagConstraints.HORIZONTAL;
        centered.add(text, position);
        identity.add(centered, BorderLayout.CENTER);
        AccessibilitySupport.describe(identity, "About Shed", "Shed version " + version + ", a local desktop text and code editor.");
        identity.setAlignmentX(Component.LEFT_ALIGNMENT);
        return identity;
    }

    private JLabel logo() {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("assets/logo/shed.png")) {
            if (input == null) return null;
            BufferedImage image = ImageIO.read(input);
            if (image == null) return null;
            int height = px(64);
            int width = Math.max(1, Math.round(height * image.getWidth() / (float) image.getHeight()));
            JLabel label = new JLabel(new ImageIcon(image.getScaledInstance(width, height, java.awt.Image.SCALE_SMOOTH)));
            label.setPreferredSize(new Dimension(width, height));
            AccessibilitySupport.describe(label, "Shed logo", "Shed application logo.");
            return label;
        } catch (IOException ignored) {
            return null;
        }
    }

    private JPanel details() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel heading = new JLabel("Build and runtime");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 2;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(0, 0, px(10), 0);
        panel.add(heading, constraints);

        int row = 1;
        row = addDetail(panel, row, "Commit", buildInfo.commit());
        row = addDetail(panel, row, "Build JDK", buildInfo.buildJava());
        row = addDetail(panel, row, "Java runtime", buildInfo.runtimeJavaDescription());
        addDetail(panel, row, "Operating system", buildInfo.operatingSystemDescription());
        return panel;
    }

    private int addDetail(JPanel panel, int row, String name, String value) {
        if (value == null) return row;
        GridBagConstraints label = new GridBagConstraints();
        label.gridx = 0;
        label.gridy = row;
        label.anchor = GridBagConstraints.NORTHWEST;
        label.insets = new Insets(0, 0, px(6), px(16));
        var labelText = new JLabel(name);
        labelText.putClientProperty("shed.muted", true);
        panel.add(labelText, label);
        GridBagConstraints content = new GridBagConstraints();
        content.gridx = 1;
        content.gridy = row;
        content.weightx = 1;
        content.fill = GridBagConstraints.HORIZONTAL;
        content.anchor = GridBagConstraints.NORTHWEST;
        content.insets = new Insets(0, 0, px(6), 0);
        var valueText = new JLabel(value);
        valueText.putClientProperty("html.disable", true);
        valueText.setToolTipText(value);
        panel.add(valueText, content);
        return row + 1;
    }

    private JPanel actions() {
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.TRAILING, px(6), px(5)));
        footer.setBorder(BorderFactory.createEmptyBorder(0, px(18), px(6), px(18)));
        JButton copy = FlatWorkbenchControls.button("Copy support info", WorkbenchIcons.COPY);
        copy.setToolTipText("Copy version, build, and local runtime details.");
        copy.addActionListener(event -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(buildInfo.render()), null);
            copy.setText("Copied");
        });
        footer.add(copy);
        JButton help = FlatWorkbenchControls.button("Shed Help");
        help.addActionListener(event -> editor.showHelp(""));
        footer.add(help);
        JButton close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        footer.add(close);
        getRootPane().setDefaultButton(close);
        return footer;
    }

    private static int px(int size) { return WorkbenchStyle.px(size); }
}
