package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.DefaultListModel;
import javax.swing.table.DefaultTableModel;

final class GitHunksPanel extends JPanel {
    interface Loader {
        GitChangesWorkbenchModel.Snapshot status();
        GitChangesWorkbenchModel.Diff diff(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change);
        String open(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change, GitChangesWorkbenchModel.Diff diff,
            GitHunkNavigation.Hunk hunk);
    }

    private final Texteditor editor;
    private final Loader loader;
    private final JLabel state = new JLabel("Loading Git status…");
    private final JLabel repository = new JLabel("Repository: resolving…");
    private final DefaultTableModel changes = new DefaultTableModel(new Object[] { "Index", "Worktree", "Path" }, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable changeTable = new JTable(changes);
    private final DefaultListModel<GitHunkNavigation.Hunk> hunks = new DefaultListModel<>();
    private final JList<GitHunkNavigation.Hunk> hunkList = new JList<>(hunks);
    private final ChangeDiffView diffText = SourceControlPanel.diffView();
    private final JButton refresh = FlatWorkbenchControls.button("Refresh");
    private final JButton openFile = FlatWorkbenchControls.button("Open File");
    private final JButton goToHunk = FlatWorkbenchControls.button("Go to Hunk");
    private int statusRequestId;
    private int diffRequestId;
    private GitChangesWorkbenchModel.Snapshot snapshot;
    private GitChangesWorkbenchModel.Diff diff;
    private GitChangesWorkbenchModel.Change diffChange;
    private boolean loadingDiff;

    static void showFor(Texteditor editor, Loader loader) {
        GitHunksPanel dialog = new GitHunksPanel(editor, loader);
        SourceControlPanel.open(editor, SourceControlPanel.Section.HUNKS, dialog);
        dialog.refresh();
    }

    private GitHunksPanel(Texteditor editor, Loader loader) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.loader = loader;
        AccessibilitySupport.describe(changeTable, "Git changed files", "Changed files in the current repository.");
        AccessibilitySupport.describe(hunkList, "Git diff hunks", "Diff hunks for the selected changed file.");
        AccessibilitySupport.describe(diffText, "Git diff", "Read-only diff for the selected file or hunk.");
        repository.putClientProperty("html.disable", true);
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        add(header(), BorderLayout.NORTH);
        var split = content();
        add(split, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        javax.swing.SwingUtilities.invokeLater(() -> split.setDividerLocation(0.35));
        javax.swing.SwingUtilities.invokeLater(() -> ((JSplitPane) split.getBottomComponent()).setDividerLocation(0.25));
    }

    private JPanel header() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        panel.add(repository, BorderLayout.NORTH);
        state.setHorizontalAlignment(SwingConstants.LEFT);
        panel.add(state, BorderLayout.SOUTH);
        return panel;
    }

    private JSplitPane content() {
        changeTable.setFillsViewportHeight(true);
        changeTable.setShowGrid(false);
        changeTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        changeTable.setDefaultRenderer(Object.class, WorkbenchStyle.plainCellRenderer());
        changeTable.getTableHeader().setReorderingAllowed(false);
        changeTable.getColumnModel().getColumn(2).setPreferredWidth(420);
        WorkbenchStyle.emptyText(changeTable, "No changed files");
        changeTable.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting()) return;
            resetDiff();
            if (refresh.isEnabled() && selectedChange() != null && diffEnabled()) viewDiff();
        });
        hunkList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        WorkbenchStyle.emptyText(hunkList, "No hunks loaded");
        hunkList.addListSelectionListener(event -> updateActions());
        JScrollPane changedFiles = new JScrollPane(changeTable);
        changedFiles.setBorder(BorderFactory.createTitledBorder("Changed files"));
        JScrollPane diffScroll = new JScrollPane(diffText);
        diffScroll.setBorder(BorderFactory.createTitledBorder("Diff"));
        JScrollPane hunkScroll = new JScrollPane(hunkList);
        hunkScroll.setBorder(BorderFactory.createTitledBorder("Hunks"));
        JSplitPane details = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, hunkScroll, diffScroll);
        details.setResizeWeight(0.24);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, changedFiles, details);
        split.setResizeWeight(0.35);
        return split;
    }

    private JPanel actions() {
        refresh.addActionListener(event -> refresh());
        openFile.addActionListener(event -> openFile());
        goToHunk.addActionListener(event -> goToHunk());
        JPanel panel = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 4)));
        panel.add(refresh);
        panel.add(openFile);
        panel.add(goToHunk);
        updateActions();
        return panel;
    }

    void reloadDiff() { refresh(); }

    private void refresh() {
        int expectedRequest = ++statusRequestId;
        refresh.setEnabled(false);
        resetDiff();
        state.setText("Refreshing Git status…");
        editor.asyncJobService.submit("Git changes refresh", token -> loader.status(), (job, result, error) -> {
            if (!isDisplayable() || expectedRequest != statusRequestId) return;
            refresh.setEnabled(true);
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null) {
                repository.setText("Repository: unavailable");
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
                changes.setRowCount(0);
                snapshot = null;
                resetDiff();
                return;
            }
            render(result);
        });
    }

    private void render(GitChangesWorkbenchModel.Snapshot result) {
        snapshot = result;
        repository.setText(snapshot.root().isBlank() ? "Repository: unavailable" : "Repository: " + snapshot.root());
        repository.setToolTipText(snapshot.root());
        String branch = snapshot.branch().isBlank() ? "" : "  Branch: " + snapshot.branch();
        state.setText(snapshot.detail() + branch);
        changes.setRowCount(0);
        for (GitChangesWorkbenchModel.Change change : snapshot.changes()) {
            changes.addRow(new Object[] { change.indexStatus(), change.worktreeStatus(), change.displayPath() });
        }
        resetDiff();
        if (changes.getRowCount() > 0) changeTable.setRowSelectionInterval(0, 0);
    }

    private void viewDiff() {
        if (!diffEnabled()) {
            state.setText("Git diff navigation disabled by git.diffs.enabled=false");
            return;
        }
        GitChangesWorkbenchModel.Change change = selectedChange();
        if (change == null) {
            state.setText("Select a changed file first.");
            return;
        }
        int expectedRequest = ++diffRequestId;
        var captured = snapshot;
        loadingDiff = true;
        updateActions();
        state.setText("Loading diff for " + change.displayPath() + "…");
        editor.asyncJobService.submit("Git diff: " + change.path(), token -> loader.diff(captured, change), (job, result, error) -> {
            if (!isDisplayable() || expectedRequest != diffRequestId) return;
            loadingDiff = false;
            updateActions();
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null) {
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
                return;
            }
            if (!diffEnabled()) {
                resetDiff();
                state.setText("Git diff navigation disabled by git.diffs.enabled=false");
                return;
            }
            diff = result;
            diffChange = change;
            diffText.showPatch(result.content(), editor.editorUiController.resolveGitDiffFont());
            hunks.clear();
            for (GitHunkNavigation.Hunk hunk : result.hunks()) hunks.addElement(hunk);
            state.setText(result.detail());
            updateActions();
        });
    }

    private void resetDiff() {
        diffRequestId++;
        loadingDiff = false;
        diff = null;
        diffChange = null;
        hunks.clear();
        diffText.setText("");
        updateActions();
    }

    private void updateActions() {
        var change = selectedChange();
        boolean ready = refresh.isEnabled() && change != null;
        openFile.setEnabled(ready);
        openFile.setVisible(change != null);
        goToHunk.setVisible(change != null && hunkList.getSelectedValue() != null);
        goToHunk.setEnabled(ready && !loadingDiff && diffEnabled() && change.equals(diffChange)
            && hunkList.getSelectedValue() != null);
    }

    private void openFile() {
        GitChangesWorkbenchModel.Change change = selectedChange();
        if (change == null) {
            state.setText("Select a changed file first.");
            return;
        }
        state.setText(loader.open(snapshot, change, diff, null));
    }

    private void goToHunk() {
        if (!diffEnabled()) {
            state.setText("Git diff navigation disabled by git.diffs.enabled=false");
            return;
        }
        GitChangesWorkbenchModel.Change change = selectedChange();
        GitHunkNavigation.Hunk hunk = hunkList.getSelectedValue();
        if (change == null || hunk == null) {
            state.setText("Select a changed file and hunk first.");
            return;
        }
        if (!change.equals(diffChange)) {
            state.setText("Load the selected file's current diff before navigating a hunk.");
            return;
        }
        state.setText(loader.open(snapshot, change, diff, hunk));
    }

    private GitChangesWorkbenchModel.Change selectedChange() {
        if (snapshot == null) return null;
        int row = changes.getRowCount() == 0 ? -1 : changeTable.getSelectedRow();
        return row < 0 || row >= snapshot.changes().size() ? null : snapshot.changes().get(row);
    }

    private boolean diffEnabled() {
        return editor.configManager.getGitDiffsEnabled();
    }
}
