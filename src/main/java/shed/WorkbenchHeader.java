package shed;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.*;
import java.util.Map;
import javax.swing.*;

/** Frequent actions above the editor and Explorer. */
final class WorkbenchHeader extends JPanel {
    private final Texteditor editor;
    private final DocumentWorkspace documents;
    private final JButton explorer;
    private final JButton preview;
    private final JButton split;

    WorkbenchHeader(Texteditor editor) {
        super(new BorderLayout(8, 0));
        this.editor = editor;
        documents = editor.documents;
        setName("workbench.navigation");
        explorer = button("Toggle Explorer", WorkbenchIcons.FOLDER);
        explorer.addActionListener(event -> toggleExplorer());
        add(explorer, BorderLayout.WEST);
        split = button("Split and focus", WorkbenchIcons.SPLIT);
        split.addActionListener(event -> splitMenu().show(split, 0, split.getHeight()));
        preview = button("Markdown Preview", WorkbenchIcons.EYE);
        preview.addActionListener(event -> {
            if (!editor.agentOwnsEditor()) show(editor.markdownController.openPreview());
        });
        var actions = new JPanel();
        actions.setLayout(new BoxLayout(actions, BoxLayout.LINE_AXIS));
        actions.setOpaque(false);
        actions.add(preview);
        actions.add(split);
        add(actions, BorderLayout.EAST);
        refreshAppearance();
    }

    private JButton button(String name, Icon icon) {
        JButton button = FlatWorkbenchControls.button(null, icon);
        button.setName("workbench." + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '.'));
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE,
            FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setToolTipText(name);
        AccessibilitySupport.describe(button, name, name + " in the current workbench. Existing keyboard shortcuts remain available.");
        return button;
    }

    private JPopupMenu splitMenu() {
        JPopupMenu menu = new PopupMotion.Menu(editor.getRootPane());
        item(menu, "Split side by side", () -> show(documents.split(true)));
        item(menu, "Split above and below", () -> show(documents.split(false)));
        menu.addSeparator();
        item(menu, "Focus next pane", () -> show(editor.cycleWindowFocus()));
        item(menu, "Balance splits", () -> show(editor.equalizeWindows()));
        item(menu, "Close current pane", () -> show(documents.closeWindow(false)));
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
        setBackground(config.getStatusBarBackground());
        Color hover = config.getRaisedSurfaceColor();
        Color pressed = config.getSelectionColor();
        var style = Map.of("hoverBackground", hover, "toolbar.selectedBackground", pressed,
            "toolbar.hoverBackground", hover, "toolbar.pressedBackground", pressed);
        styleButton(explorer, font, style);
        styleButton(preview, font, style);
        styleButton(split, font, style);
        refreshDensity(); refresh();
    }

    private void styleButton(JButton button, Font font, Map<String, ?> style) {
        var config = editor.configManager;
        button.setFont(font);
        button.setForeground(config.getEditorForeground());
        button.setBackground(config.getStatusBarBackground());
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
        sizeButton(explorer, height);
        sizeButton(preview, height);
        sizeButton(split, height);
        revalidate(); repaint();
    }

    private static void sizeButton(JButton button, int height) {
        Dimension size = new Dimension(height, height);
        button.setPreferredSize(size);
        button.setMinimumSize(size);
        button.setMaximumSize(size);
    }

    void refresh() {
        EditorPane pane = editor.getActivePane();
        FileBuffer buffer = pane == null ? null : pane.getBuffer();
        boolean markdown = buffer != null && buffer.getFileType() == FileType.MARKDOWN && pane.getTerminalPane() == null;
        preview.setVisible(markdown);
        preview.setEnabled(markdown && !buffer.isLargeFile() && !editor.agentOwnsEditor());
        if (editor.explorerSidebar != null) {
            boolean open = editor.explorerSidebar.showingExplorer();
            if (explorer.getModel().isSelected() != open) explorer.getModel().setSelected(open);
        }
        setVisible(!editor.goyoModeEnabled);
    }
}
