package shed;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatButtonBorder;
import com.formdev.flatlaf.ui.FlatButtonUI;
import java.awt.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import javax.swing.*;

/** Workspace context and frequent actions above the editor and Explorer. */
final class WorkbenchHeader extends JPanel {
    private final Texteditor editor;
    private final DocumentWorkspace documents;
    private final JPanel workspace = new JPanel();
    private final JPanel actions = new JPanel();
    private final JLabel workspaceName = new JLabel();
    private final JButton find;
    private final JButton explorer;
    private Path displayedRoot;

    WorkbenchHeader(Texteditor editor) {
        super(new BorderLayout(8, 0));
        this.editor = editor;
        documents = editor.documents;
        setName("workbench.navigation");
        workspace.setLayout(new BoxLayout(workspace, BoxLayout.LINE_AXIS));
        actions.setLayout(new BoxLayout(actions, BoxLayout.LINE_AXIS));
        workspace.setOpaque(false);
        actions.setOpaque(false);
        explorer = action(workspace, "Toggle Explorer", null, WorkbenchIcons.FOLDER, this::toggleExplorer);
        workspaceName.putClientProperty("html.disable", true);
        workspaceName.setText("Shed");
        workspaceName.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        workspace.add(workspaceName);
        add(workspace, BorderLayout.CENTER);
        find = action(actions, "Find file", "Go to file", WorkbenchIcons.SEARCH, () -> show(editor.showFileFinder()));
        action(actions, "Commands", null, WorkbenchIcons.COMMANDS, () -> show(editor.showCommandPalette()));
        JButton split = action(actions, "Split and focus", null, WorkbenchIcons.SPLIT, null);
        split.addActionListener(event -> splitMenu().show(split, 0, split.getHeight()));
        JButton tools = action(actions, "Tools", null, WorkbenchIcons.TOOLS, null);
        tools.addActionListener(event -> toolMenu().show(tools, 0, tools.getHeight()));
        action(actions, "Settings", null, WorkbenchIcons.SETTINGS, () -> show(editor.showSettingsInspector()));
        add(actions, BorderLayout.EAST);
        refreshAppearance();
    }

    private JButton action(JPanel group, String name, String label, Icon icon, Runnable action) {
        JButton button = new JButton(label, icon) {
            @Override public void updateUI() {
                setUI(new HeaderButtonUI());
            }
        };
        button.setName("workbench." + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '.'));
        if (label == null) button.putClientProperty(FlatClientProperties.BUTTON_TYPE,
            FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setToolTipText(name);
        AccessibilitySupport.describe(button, name, name + " in the current workbench. Existing keyboard shortcuts remain available.");
        if (action != null) button.addActionListener(event -> action.run());
        group.add(button);
        return button;
    }

    /** Supply toolbar padding locally because the other screens still use Shed's Swing defaults. */
    private static final class HeaderButtonUI extends FlatButtonUI {
        HeaderButtonUI() { super(false); }

        @Override protected void installDefaults(AbstractButton button) {
            super.installDefaults(button);
            button.setBorder(new HeaderButtonBorder());
        }
    }

    private static final class HeaderButtonBorder extends FlatButtonBorder {
        HeaderButtonBorder() {
            arc = 8;
            focusWidth = 1;
            borderWidth = 1;
            borderColor = UIManager.getColor("shed.border");
            focusColor = UIManager.getColor("shed.focus");
            focusedBorderColor = focusColor;
            toolbarFocusColor = focusColor;
            toolbarMargin = new Insets(3, 3, 3, 3);
            toolbarSpacingInsets = new Insets(1, 2, 1, 2);
        }
    }

    private JPopupMenu splitMenu() {
        JPopupMenu menu = new JPopupMenu();
        item(menu, "Split side by side", () -> show(documents.split(true)));
        item(menu, "Split above and below", () -> show(documents.split(false)));
        menu.addSeparator();
        item(menu, "Focus next pane", () -> show(editor.cycleWindowFocus()));
        item(menu, "Balance splits", () -> show(editor.equalizeWindows()));
        item(menu, "Close current pane", () -> show(documents.closeWindow(false)));
        prepare(menu); return menu;
    }

    private JPopupMenu toolMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (ToolWindowHost.Tab tab : ToolWindowHost.Tab.values()) {
            item(menu, ToolWindowHost.title(tab), () -> {
                editor.showToolWindow(tab);
                if (editor.toolWindowHost != null) editor.toolWindowHost.focus(tab);
            });
        }
        menu.addSeparator();
        item(menu, "Hide docked tools", () -> { editor.hideToolWindow(); editor.requestActivePaneFocus(); });
        item(menu, "Return detached tools to dock", () -> { if (editor.toolWindowHost != null) editor.toolWindowHost.reattachAll(); });
        prepare(menu); return menu;
    }

    private static void item(JPopupMenu menu, String title, Runnable action) {
        JMenuItem item = new JMenuItem(title); item.addActionListener(event -> action.run()); menu.add(item);
    }

    private void prepare(JPopupMenu menu) {
        editor.editorUiController.applyUiTheme(menu); editor.editorUiController.applyUiFont(menu);
    }

    private void toggleExplorer() {
        boolean open = editor.explorerSidebar.isOpen();
        String message = editor.showFileTree("");
        if (editor.explorerSidebar.isOpen() == open) show(message);
        else refresh();
    }

    private void show(String message) { if (message != null && !message.isBlank()) editor.showMessage(message); refresh(); }

    void refreshAppearance() {
        var config = editor.configManager;
        Font font = editor.stagedStartupPending ? editor.stagedStartupFont : editor.resolveUiFont();
        setFont(font);
        workspaceName.setFont(font.deriveFont(Font.BOLD));
        workspaceName.setForeground(config.getEditorForeground());
        setBackground(config.getStatusBarBackground());
        Color hover = config.getRaisedSurfaceColor();
        Color pressed = config.getSelectionColor();
        var style = Map.of("hoverBackground", hover, "toolbar.selectedBackground", pressed,
            "toolbar.hoverBackground", hover, "toolbar.pressedBackground", pressed);
        styleButton(explorer, font, style);
        for (Component component : actions.getComponents()) styleButton((JButton) component, font, style);
        refreshDensity(); refresh();
    }

    private void styleButton(JButton button, Font font, Map<String, ?> style) {
        var config = editor.configManager;
        button.setFont(font);
        button.setForeground(config.getEditorForeground());
        button.setBackground(button == find ? config.getFloatingSurfaceColor() : config.getStatusBarBackground());
        button.putClientProperty(FlatClientProperties.STYLE, style);
    }

    void refreshDensity() {
        double zoom = editor.configManager.getUiZoom();
        int barHeight = editor.configManager.getUiDensity().controlHeight(getFontMetrics(getFont()), zoom);
        int height = Math.max(UiZoom.scale(30, zoom), getFontMetrics(getFont()).getHeight() + UiZoom.scale(10, zoom));
        int vertical = Math.max(0, (barHeight - height) / 2);
        int padding = UiZoom.scale(10, zoom);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(vertical, padding, vertical, padding)));
        sizeButton(explorer, height, height);
        for (Component component : actions.getComponents()) {
            JButton button = (JButton) component;
            int width = button == find ? button.getFontMetrics(button.getFont()).stringWidth(button.getText())
                + button.getIcon().getIconWidth() + UiZoom.scale(28, zoom) : height;
            sizeButton(button, width, height);
        }
        revalidate(); repaint();
    }

    private static void sizeButton(JButton button, int width, int height) {
        Dimension size = new Dimension(width, height);
        button.setPreferredSize(size);
        button.setMinimumSize(size);
        button.setMaximumSize(size);
    }

    void refresh() {
        Path root = documents.activeRoot();
        if (!Objects.equals(root, displayedRoot)) {
            displayedRoot = root;
            Path leaf = root == null ? null : root.getFileName();
            workspaceName.setText(root == null ? "Shed" : leaf == null ? root.toString() : leaf.toString());
            workspaceName.setToolTipText(root == null ? null : "Workspace: " + root);
        }
        if (editor.explorerSidebar != null) {
            boolean open = editor.explorerSidebar.showingExplorer();
            if (explorer.getModel().isSelected() != open) explorer.getModel().setSelected(open);
        }
        setVisible(!editor.goyoModeEnabled);
    }
}
