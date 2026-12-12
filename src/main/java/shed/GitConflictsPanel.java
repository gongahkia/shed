package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTabbedPane;
import javax.swing.ListSelectionModel;

final class GitConflictsPanel extends JPanel {
    enum Operation {
        MERGE("Merge"), REBASE("Rebase");
        final String label;
        Operation(String label) { this.label = label; }
    }

    record Load(List<GitConflictResolutionModel.Conflict> conflicts, String detail, Operation operation) {
        Load(List<GitConflictResolutionModel.Conflict> conflicts, String detail) {
            this(conflicts, detail, null);
        }
        Load {
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
            detail = detail == null ? "" : detail;
        }
    }

    interface Loader {
        Load load();
        String apply(GitConflictResolutionModel.Conflict conflict, String result);
        /** byAgent: an agent pressed Continue through shed ctl git continue (aborting stays with the person). */
        String finish(Operation operation, boolean abort, boolean byAgent, AsyncJobService.JobToken token);
    }

    private final Texteditor editor;
    private final Loader loader;
    private final JLabel state = new JLabel("Loading unresolved Git conflicts…");
    private final DefaultListModel<GitConflictResolutionModel.Conflict> conflicts = new DefaultListModel<>();
    private final JList<GitConflictResolutionModel.Conflict> conflictList = new JList<>(conflicts);
    private final JTextArea base = readOnly();
    private final JTextArea ours = readOnly();
    private final JTextArea theirs = readOnly();
    private JSplitPane details;
    private final JTextArea result = new JTextArea();
    private final JButton refresh = FlatWorkbenchControls.button("Refresh");
    private final JButton apply = FlatWorkbenchControls.button("Apply Resolution");
    private final JButton continueOperation = FlatWorkbenchControls.button("Continue");
    private final JButton abortOperation = FlatWorkbenchControls.button("Abort…");
    private Operation operation;
    private int loadRequestId;
    private boolean applying;
    private boolean hasLoaded;
    private String lastFinish = "";

    static void showFor(Texteditor editor, Loader loader) {
        GitConflictsPanel dialog = new GitConflictsPanel(editor, loader);
        SourceControlPanel.open(editor, SourceControlPanel.Section.CONFLICTS, dialog);
        dialog.refresh();
    }

    private GitConflictsPanel(Texteditor editor, Loader loader) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.loader = loader;
        AccessibilitySupport.describe(conflictList, "Git conflicts", "Unresolved files in the current repository.");
        AccessibilitySupport.describe(result, "Conflict resolution result", "Editable resolution content for the selected conflict.");
        state.putClientProperty("html.disable", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        add(header(), BorderLayout.NORTH);
        var split = content();
        add(split, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        javax.swing.SwingUtilities.invokeLater(() -> split.setDividerLocation(0.23));
        javax.swing.SwingUtilities.invokeLater(() -> ((JSplitPane) split.getRightComponent()).setDividerLocation(0.43));
    }

    private JPanel header() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        panel.add(state, BorderLayout.CENTER);
        return panel;
    }

    private JSplitPane content() {
        conflictList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        conflictList.setCellRenderer(renderer);
        WorkbenchStyle.emptyText(conflictList, "No unresolved files");
        conflictList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showConflict(conflictList.getSelectedValue());
        });
        JScrollPane list = new JScrollPane(conflictList);
        list.setBorder(BorderFactory.createTitledBorder("Unresolved files"));
        list.setMinimumSize(new java.awt.Dimension(0, 0));
        var sides = new JTabbedPane();
        sides.addTab("Ours", new JScrollPane(ours));
        sides.addTab("Theirs", new JScrollPane(theirs));
        sides.addTab("Base", new JScrollPane(base));
        details = new JSplitPane(JSplitPane.VERTICAL_SPLIT, sides, scroll(result, "Resolution"));
        details.setResizeWeight(0.43);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, details);
        split.setResizeWeight(0.2);
        return split;
    }

    private JPanel actions() {
        refresh.addActionListener(event -> refresh());
        apply.addActionListener(event -> apply());
        continueOperation.addActionListener(event -> finish(false, false));
        abortOperation.addActionListener(event -> finish(true, false));
        JPanel panel = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 4)));
        panel.add(refresh);
        panel.add(apply);
        panel.add(continueOperation);
        panel.add(abortOperation);
        updateSelectionActions();
        return panel;
    }

    private void refresh() {
        if (applying) return;
        int expected = ++loadRequestId;
        refresh.setEnabled(false);
        updateSelectionActions();
        state.setText("Loading unresolved Git conflicts…");
        editor.asyncJobService.submit("Git conflict refresh", token -> loader.load(), (job, loaded, error) -> {
            if (!isDisplayable() || expected != loadRequestId) return;
            refresh.setEnabled(true);
            hasLoaded = true;
            operation = null;
            conflicts.clear();
            clearSides();
            updateSelectionActions();
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || loaded == null) {
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
                return;
            }
            for (GitConflictResolutionModel.Conflict conflict : loaded.conflicts()) conflicts.addElement(conflict);
            operation = loaded.operation();
            state.setText((operation == null ? "" : operation.label + " in progress · ") + loaded.detail());
            if (!loaded.conflicts().isEmpty()) conflictList.setSelectedIndex(0);
            updateSelectionActions();
        });
    }

    private void apply() {
        GitConflictResolutionModel.Conflict conflict = conflictList.getSelectedValue();
        if (conflict == null) {
            state.setText("Select an unresolved file first.");
            return;
        }
        String resolution = result.getText();
        String validation = GitConflictResolutionModel.validateResult(resolution);
        if (validation != null) {
            state.setText(validation);
            return;
        }
        applying = true;
        refresh.setEnabled(false);
        conflictList.setEnabled(false);
        updateSelectionActions();
        editor.asyncJobService.submit("Git conflict apply: " + conflict.path(), token -> loader.apply(conflict, resolution), (job, message, error) -> {
            if (!isDisplayable()) return;
            applying = false;
            refresh.setEnabled(true);
            conflictList.setEnabled(true);
            updateSelectionActions();
            state.setText(job.getStatus() == AsyncJobService.Status.SUCCEEDED && message != null
                ? message : error == null ? job.getErrorMessage() : error.getMessage());
        });
    }

    private void showConflict(GitConflictResolutionModel.Conflict conflict) {
        updateSelectionActions();
        if (conflict == null) {
            clearSides();
            return;
        }
        base.setText(conflict.base().display());
        ours.setText(conflict.ours().display());
        theirs.setText(conflict.theirs().display());
        result.setText(conflict.sourceContent());
        result.setCaretPosition(0);
        state.setText((operation == null ? "" : operation.label + " in progress · ") + GitChangesWorkbenchModel.safePath(conflict.path()));
    }

    private void updateSelectionActions() {
        boolean canEdit = refresh.isEnabled() && !applying && conflictList.getSelectedValue() != null;
        boolean hasSelection = conflictList.getSelectedValue() != null;
        details.setVisible(hasSelection);
        apply.setVisible(hasSelection);
        apply.setEnabled(canEdit);
        result.setEditable(canEdit);
        abortOperation.setVisible(operation != null);
        continueOperation.setVisible(operation != null && conflicts.isEmpty());
        abortOperation.setEnabled(operation != null && refresh.isEnabled());
        continueOperation.setEnabled(operation != null && refresh.isEnabled() && conflicts.isEmpty());
    }

    private void finish(boolean abort, boolean byAgent) {
        Operation current = operation;
        if (current == null || applying) return;
        if (abort && javax.swing.JOptionPane.showConfirmDialog(this, "Abort the active " + current.label.toLowerCase(java.util.Locale.ROOT) + "?",
                "Confirm Abort", javax.swing.JOptionPane.YES_NO_OPTION, javax.swing.JOptionPane.WARNING_MESSAGE)
                != javax.swing.JOptionPane.YES_OPTION) return;
        applying = true;
        refresh.setEnabled(false);
        updateSelectionActions();
        editor.asyncJobService.submit(current.label, token -> loader.finish(current, abort, byAgent, token), (job, message, error) -> {
            applying = false;
            lastFinish = message == null ? job.getErrorMessage() : message;
            if (!isDisplayable()) return;
            editor.showMessage(message == null ? job.getErrorMessage() : message);
            refresh();
        });
    }

    // For AgentGitActions: the list, the resolution field and the buttons a person would use.
    JList<GitConflictResolutionModel.Conflict> agentList() { return conflictList; }
    JTextArea agentResult() { return result; }
    JButton agentApplyButton() { return apply; }
    JButton agentContinueButton() { return continueOperation; }
    boolean agentReady() { return hasLoaded && refresh.isEnabled() && !applying; }
    String agentState() { return state.getText(); }
    String agentLastFinish() { return lastFinish; }
    Operation agentOperation() { return operation; }
    java.util.List<String> agentPaths() {
        var paths = new java.util.ArrayList<String>();
        for (int i = 0; i < conflicts.size(); i++) paths.add(conflicts.get(i).path());
        return paths;
    }
    GitConflictResolutionModel.Conflict agentSelect(String path) {
        for (int i = 0; i < conflicts.size(); i++) if (conflicts.get(i).path().equals(path)) { conflictList.setSelectedIndex(i); return conflicts.get(i); }
        return null;
    }
    void agentApply() { apply(); }
    void agentContinue() { lastFinish = ""; finish(false, true); }

    private void clearSides() {
        base.setText("");
        ours.setText("");
        theirs.setText("");
        result.setText("");
    }

    private static JTextArea readOnly() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(false);
        return area;
    }

    private static JScrollPane scroll(JTextArea area, String title) {
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createTitledBorder(title));
        return scroll;
    }
}
