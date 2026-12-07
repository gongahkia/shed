package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;

final class WorkspaceFoldersDialog extends JDialog {
    private final Texteditor editor;
    private final WorkspaceFoldersApplication controller;
    private final DefaultListModel<String> folders = new DefaultListModel<>();
    private final JList<String> list = new JList<>(folders);
    private final JButton open = button("Open", this::open);
    private final javax.swing.JMenuItem remove = FlatWorkbenchControls.menuItem("Remove Folder…", this::remove);
    private java.util.List<java.nio.file.Path> visibleRoots = java.util.List.of();

    static void showFor(Texteditor editor, WorkspaceFoldersApplication controller) {
        WorkspaceFoldersDialog dialog = new WorkspaceFoldersDialog(editor, controller);
        dialog.setVisible(true);
    }

    private WorkspaceFoldersDialog(Texteditor editor, WorkspaceFoldersApplication controller) {
        super(editor, "Workspace Folders", false);
        this.editor = editor;
        this.controller = controller;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout(8, 8)));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(JList<?> source, Object value, int index, boolean selected, boolean focus) {
                putClientProperty("html.disable", true);
                super.getListCellRendererComponent(source, value, index, selected, focus);
                String path = index >= 0 && index < visibleRoots.size() ? visibleRoots.get(index).toString() : "";
                setToolTipText(path); getAccessibleContext().setAccessibleName(value + ", " + path);
                return this;
            }
        });
        list.setToolTipText("");
        AccessibilitySupport.describe(list, "Workspace folders", "Folders in this workspace. Press Enter to activate the selected folder.");
        WorkbenchStyle.emptyText(list, "No workspace folders");
        list.addListSelectionListener(event -> {
            open.setEnabled(list.getSelectedIndex() >= 0);
            remove.setEnabled(list.getSelectedIndex() >= 0);
        });
        list.registerKeyboardAction(event -> open(), javax.swing.KeyStroke.getKeyStroke("ENTER"), javax.swing.JComponent.WHEN_FOCUSED);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = list.locationToIndex(event.getPoint());
                if (event.getButton() == MouseEvent.BUTTON1 && event.getClickCount() == 2 && row >= 0
                    && list.getCellBounds(row, row).contains(event.getPoint())) open();
            }
        });
        open.setEnabled(false);
        remove.setEnabled(false);
        JScrollPane scroll = new JScrollPane(list);
        int inset = WorkbenchStyle.px(10);
        scroll.setBorder(BorderFactory.createEmptyBorder(inset, inset, 0, inset));
        add(scroll, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 680, 360);
        pack();
        setLocationRelativeTo(editor);
        refresh();
    }

    private JPanel actions() {
        var panel = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 4)));
        panel.add(button("Add Folder…", this::add));
        panel.add(open);
        panel.add(FlatWorkbenchControls.more(FlatWorkbenchControls.menuItem("Refresh", this::refresh), remove));
        panel.add(button("Close", this::dispose));
        return panel;
    }

    private void add() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        editor.editorUiController.applyUiTheme(chooser);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        message(controller.addFolder(chooser.getSelectedFile().toPath(), false));
        refresh();
    }

    private void open() {
        int index = list.getSelectedIndex();
        if (index < 0) { message("Select a workspace folder."); return; }
        message(controller.activateFolder(visibleRoots.get(index), true));
        refresh();
    }

    private void remove() {
        int index = list.getSelectedIndex();
        if (index < 0) { message("Select a workspace folder."); return; }
        if (JOptionPane.showConfirmDialog(this, "Remove this folder from the workspace? Files are not deleted.", "Remove Workspace Folder",
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        message(controller.removeFolder(visibleRoots.get(index)));
        refresh();
    }

    private void refresh() {
        int prior = list.getSelectedIndex();
        folders.clear();
        visibleRoots = controller.roots();
        for (java.nio.file.Path root : visibleRoots) {
            folders.addElement(controller.displayRoot(root) + (root.equals(controller.activeRoot()) ? "  ·  Active" : ""));
        }
        if (!folders.isEmpty()) list.setSelectedIndex(Math.max(0, Math.min(prior, folders.size() - 1)));
    }

    private void message(String value) { editor.showMessage(value); }
    private static JButton button(String text, Runnable action) { JButton button = FlatWorkbenchControls.button(text); button.addActionListener(event -> action.run()); return button; }
}
