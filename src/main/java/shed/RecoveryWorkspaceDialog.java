package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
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
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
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
    private final JButton restore = FlatWorkbenchControls.button("Restore Selected");
    private final FileVersionPreview preview;
    private final ChangeDiffView diff = new ChangeDiffView();
    private final CardLayout previewLayout = new CardLayout();
    private final JPanel previews = new JPanel(previewLayout);
    private final JComboBox<ComparisonView> comparisonView = new JComboBox<>(ComparisonView.values());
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
            return EntryView.unavailable(entry, "Scratch document", "No original file exists for this scratch document.");
        }
        try {
            Path path = Path.of(entry.path());
            if (!Files.isRegularFile(path)) {
                return EntryView.unavailable(entry, "Original file missing", "Original file is unavailable: " + entry.path());
            }
            return new EntryView(entry, "Current disk content", FileVersionPreview.readDiskText(path), true);
        } catch (IOException | RuntimeException error) {
            return EntryView.unavailable(entry, "Original file unavailable", "Original file is unavailable: " + entry.path());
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
        AccessibilitySupport.describe(table, "Recovery snapshots", "Check the drafts to restore. Select a row to compare its draft with disk.");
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
        var compareActions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(6), 0));
        comparisonView.setName("recovery.comparisonView");
        AccessibilitySupport.describe(comparisonView, "Disk comparison view", "Choose Amp-style, Git-style, or a colored side-by-side diff.");
        compareActions.add(comparisonView);
        heading.add(compareActions, BorderLayout.EAST);
        comparisonView.addActionListener(event -> updateDiskPreview());
        diff.setName("recovery.diff");
        diff.putClientProperty(javax.swing.JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        diff.putClientProperty("shed.git.diffTypography", true);
        AccessibilitySupport.describe(diff, "Disk comparison", "Changes from the disk version to the recovered draft.");
        var diffPanel = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        diffPanel.add(new JLabel("Disk Version → Recovered Draft"), BorderLayout.NORTH);
        var diffScroll = new JScrollPane(diff);
        diffScroll.setBorder(BorderFactory.createEmptyBorder());
        diffPanel.add(diffScroll, BorderLayout.CENTER);
        previews.add(preview, "text");
        previews.add(diffPanel, "diff");
        detail.add(heading, BorderLayout.NORTH);
        detail.add(previews, BorderLayout.CENTER);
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
        file.setText(entry == null ? "Select a document" : hasPath(entry) ? entry.path() : entry.name());
        file.setToolTipText(file.getText());
        updateDiskPreview();
    }

    private static boolean hasPath(RecoveryJournal.Entry entry) {
        return entry != null && entry.path() != null && !entry.path().isBlank();
    }

    private void updateDiskPreview() {
        long request = ++diskRequest;
        if (diskJob >= 0) editor.asyncJobService.cancel(diskJob);
        diskJob = -1;
        var entry = selectedEntry();
        boolean comparing = hasPath(entry);
        comparisonView.setVisible(comparing);
        var view = (ComparisonView) comparisonView.getSelectedItem();
        boolean showDiff = comparing && view.style != null;
        preview.setDraft(entry == null ? "" : entry.content());
        previewLayout.show(previews, showDiff ? "diff" : "text");
        preview.showDisk(comparing && !showDiff);
        if (!comparing) return;
        if (showDiff) showPatch("Loading disk version…");
        else preview.setDisk("Disk Version", "Loading disk version…");

        diskJob = editor.asyncJobService.submit("Read recovery comparison", token -> {
            var disk = viewFor(entry);
            if (!disk.available() || token.isCancelled()) return new DiskComparison(disk, null, null);
            return showDiff ? new DiskComparison(disk, disk.patch(view.style), null)
                : new DiskComparison(disk, null, disk.sideBySide());
        }, (job, comparison, error) -> {
            if (!isDisplayable() || request != diskRequest) return;
            diskJob = -1;
            if (comparison != null && comparison.patch() != null) {
                showPatch(comparison.patch());
            } else if (comparison != null && comparison.sideBySide() != null) {
                preview.showComparison(comparison.disk().originalState(), comparison.sideBySide());
            } else {
                comparisonView.setVisible(false);
                previewLayout.show(previews, "text");
                preview.showDisk(true);
                if (comparison != null) preview.setDisk(comparison.disk().originalState(), comparison.disk().originalContent());
                else preview.setDisk("Disk Version", "Disk preview unavailable.");
            }
        });
    }

    private void showPatch(String patch) {
        diff.showPatch(patch, editor.editorUiController.resolveGitDiffFont());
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

    private enum ComparisonView {
        AMP("Amp-style", DiffStyle.AMP), GIT("Git-style", DiffStyle.GIT), SIDE_BY_SIDE("Side by Side", null);

        final String label;
        final DiffStyle style;
        ComparisonView(String label, DiffStyle style) { this.label = label; this.style = style; }
        @Override public String toString() { return label; }
    }

    private record DiskComparison(EntryView disk, String patch, FileVersionPreview.SideBySide sideBySide) { }

    record EntryView(RecoveryJournal.Entry entry, String originalState, FileVersionPreview.PreviewText original,
            boolean available) {
        static EntryView unavailable(RecoveryJournal.Entry entry, String state, String message) {
            return new EntryView(entry, state, FileVersionPreview.bound(message), false);
        }

        String originalContent() { return original.display(); }

        FileVersionPreview.SideBySide sideBySide() {
            return FileVersionPreview.SideBySide.compare(original, FileVersionPreview.bound(entry.content()));
        }

        String patch(DiffStyle style) {
            var recovered = FileVersionPreview.bound(entry.content());
            String changes = style.format(original.content(), recovered.content());
            boolean truncated = original.truncated() || recovered.truncated();
            if (changes.isEmpty()) return truncated ? "No differences in the previewed text."
                : "No differences between the disk version and recovered draft.";
            return truncated ? "Comparing the previewed portion of each version.\n\n" + changes : changes;
        }
    }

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
