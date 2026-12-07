package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

final class RecoveryWorkspaceDialog extends JDialog {
    private final Texteditor editor;
    private final List<RecoveryJournal.Entry> entries;
    private final DefaultTableModel tableModel = new DefaultTableModel(new Object[] {"Restore", "Document"}, 0) {
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int row, int column) { return column == 0; }
    };
    private final JTable table = new JTable(tableModel);
    private final JLabel file = new JLabel(" ");
    private final JLabel selectionStatus = new JLabel(" ");
    private final JToggleButton compare = FlatWorkbenchControls.toggle("Compare with Disk");
    private final JButton restore = FlatWorkbenchControls.button("Restore Selected");
    private final FileVersionPreview preview;
    private int diskJob = -1;
    private long diskRequest;
    private Result result;

    static Result showFor(Texteditor editor, RecoveryJournal.Journal journal) {
        RecoveryWorkspaceDialog dialog = new RecoveryWorkspaceDialog(editor, journal.entries());
        dialog.setVisible(true);
        return dialog.result == null ? Result.defer() : dialog.result;
    }

    static List<EntryView> viewsFor(List<RecoveryJournal.Entry> entries) {
        if (entries == null) return List.of();
        return entries.stream().filter(java.util.Objects::nonNull).map(RecoveryWorkspaceDialog::viewFor).toList();
    }

    static EntryView viewFor(RecoveryJournal.Entry entry) {
        if (entry.path() == null || entry.path().isBlank()) {
            return new EntryView(entry, "Scratch document", "No original file exists for this scratch document.");
        }
        try {
            Path path = Path.of(entry.path());
            if (!Files.isRegularFile(path)) {
                return new EntryView(entry, "Original file missing", "Original file is unavailable: " + entry.path());
            }
            return new EntryView(entry, "Current disk content", FileVersionPreview.readDisk(path));
        } catch (IOException | RuntimeException error) {
            return new EntryView(entry, "Original file unavailable", "Original file is unavailable: " + entry.path());
        }
    }

    private RecoveryWorkspaceDialog(Texteditor editor, List<RecoveryJournal.Entry> entries) {
        super(editor, "Crash Recovery Workspace", true);
        this.editor = editor;
        this.entries = entries;
        preview = new FileVersionPreview("Recovered Draft", editor.resolveEditorFont());
        setName("recovery.dialog");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::defer);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { defer(); }
        });

        int inset = WorkbenchStyle.px(10);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(inset, inset));
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(surface);
        var split = content();
        add(split, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1060, 650);
        pack();
        split.setDividerLocation(0.30);
        setLocationRelativeTo(editor);
    }

    private JSplitPane content() {
        table.setName("recovery.files");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultRenderer(Object.class, WorkbenchStyle.plainCellRenderer());
        table.getTableHeader().setReorderingAllowed(false);
        table.putClientProperty("terminateEditOnFocusLost", true);
        AccessibilitySupport.describe(table, "Recovery snapshots", "Check the drafts to restore. Select a row to preview its draft.");
        for (var entry : entries) tableModel.addRow(new Object[] {Boolean.TRUE, entry.name()});
        tableModel.addTableModelListener(event -> updateActions());
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showSelectedPreview();
        });
        int checkboxWidth = WorkbenchStyle.px(80);
        table.getColumnModel().getColumn(0).setMinWidth(checkboxWidth);
        table.getColumnModel().getColumn(0).setMaxWidth(checkboxWidth);
        table.getColumnModel().getColumn(0).setPreferredWidth(checkboxWidth);

        var tableScroll = new JScrollPane(table);
        tableScroll.setBorder(BorderFactory.createEmptyBorder());
        tableScroll.setMinimumSize(new Dimension(0, 0));
        var detail = new JPanel(new BorderLayout(0, WorkbenchStyle.px(10)));
        var heading = new JPanel(new BorderLayout(WorkbenchStyle.px(8), 0));
        file.putClientProperty("html.disable", true);
        heading.add(file, BorderLayout.CENTER);
        heading.add(compare, BorderLayout.EAST);
        compare.addActionListener(event -> updateDiskPreview());
        detail.add(heading, BorderLayout.NORTH);
        detail.add(preview, BorderLayout.CENTER);
        detail.setMinimumSize(new Dimension(0, 0));

        if (!entries.isEmpty()) table.setRowSelectionInterval(0, 0);
        else showSelectedPreview();
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, tableScroll, detail);
        split.setResizeWeight(0.30);
        return split;
    }

    private JPanel actions() {
        restore.addActionListener(event -> restore());
        var defer = FlatWorkbenchControls.button("Defer");
        defer.addActionListener(event -> defer());
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 0)));
        actions.add(FlatWorkbenchControls.more(FlatWorkbenchControls.menuItem("Discard All…", this::discard)));
        actions.add(defer);
        actions.add(restore);
        var footer = new JPanel(new BorderLayout(8, 0));
        selectionStatus.putClientProperty("shed.muted", true);
        footer.add(selectionStatus, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        updateActions();
        return footer;
    }

    private void updateActions() {
        int checked = 0;
        for (int row = 0; row < tableModel.getRowCount(); row++) {
            if (Boolean.TRUE.equals(tableModel.getValueAt(row, 0))) checked++;
        }
        selectionStatus.setText(checked + " of " + entries.size() + " selected");
        restore.setEnabled(checked > 0);
    }

    private RecoveryJournal.Entry selectedEntry() {
        int row = table.getSelectedRow();
        return row < 0 || row >= entries.size() ? null : entries.get(row);
    }

    private void showSelectedPreview() {
        var entry = selectedEntry();
        String path = entry == null ? null : entry.path();
        boolean hasPath = path != null && !path.isBlank();
        file.setText(entry == null ? "Select a document" : hasPath ? path : entry.name());
        file.setToolTipText(file.getText());
        preview.setDraft(entry == null ? "" : entry.content());
        compare.setVisible(hasPath);
        if (!hasPath) compare.setSelected(false);
        updateDiskPreview();
    }

    private void updateDiskPreview() {
        long request = ++diskRequest;
        if (diskJob >= 0) editor.asyncJobService.cancel(diskJob);
        diskJob = -1;
        var entry = selectedEntry();
        boolean showDisk = compare.isVisible() && compare.isSelected() && entry != null;
        preview.showDisk(showDisk);
        if (!showDisk) return;
        preview.setDisk("Disk Version", "Loading disk version…");
        diskJob = editor.asyncJobService.submit("Read recovery comparison", token -> viewFor(entry), (job, view, error) -> {
            if (!isDisplayable() || request != diskRequest) return;
            diskJob = -1;
            if (view != null) preview.setDisk(view.originalState(), view.originalContent());
            else preview.setDisk("Disk Version", "Disk preview unavailable.");
        });
    }

    private void restore() {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
        List<RecoveryJournal.Entry> selected = new ArrayList<>();
        for (int row = 0; row < tableModel.getRowCount(); row++) {
            if (Boolean.TRUE.equals(tableModel.getValueAt(row, 0))) selected.add(entries.get(row));
        }
        if (selected.isEmpty()) return;
        result = Result.restore(selected);
        dispose();
    }

    private void discard() {
        int confirmation = JOptionPane.showConfirmDialog(this,
            "Discard all recovery snapshots? This cannot be undone.",
            "Discard Crash Recovery", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirmation == JOptionPane.YES_OPTION) {
            result = Result.discard();
            dispose();
        }
    }

    private void defer() {
        result = Result.defer();
        dispose();
    }

    @Override public void dispose() {
        if (diskJob >= 0) editor.asyncJobService.cancel(diskJob);
        super.dispose();
    }

    record EntryView(RecoveryJournal.Entry entry, String originalState, String originalContent) { }

    enum Decision { RESTORE, DISCARD, DEFER }

    record Result(Decision decision, List<RecoveryJournal.Entry> entries) {
        static Result restore(List<RecoveryJournal.Entry> entries) {
            return new Result(Decision.RESTORE, List.copyOf(entries));
        }

        static Result discard() {
            return new Result(Decision.DISCARD, List.of());
        }

        static Result defer() {
            return new Result(Decision.DEFER, List.of());
        }
    }
}
