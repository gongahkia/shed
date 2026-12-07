package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

final class GitWorktreesPanel extends JPanel {
    interface Loader {
        GitRepositoryModel.Snapshot load(AsyncJobService.JobToken token);
        String createWorktree(String path, String branch, boolean createBranch, AsyncJobService.JobToken token);
        String removeWorktree(GitRepositoryModel.Worktree worktree, AsyncJobService.JobToken token);
        String stashPush(String message, AsyncJobService.JobToken token);
        String stashApply(GitRepositoryModel.Stash stash, boolean pop, AsyncJobService.JobToken token);
        String stashDrop(GitRepositoryModel.Stash stash, AsyncJobService.JobToken token);
        String openWorktree(GitRepositoryModel.Worktree worktree);
    }

    private final Texteditor editor;
    private final Loader loader;
    private final JLabel repository = new JLabel("Repository: resolving…");
    private final JLabel state = new JLabel("Loading worktrees and stashes…");
    private final javax.swing.DefaultListModel<GitRepositoryModel.Worktree> worktrees = new javax.swing.DefaultListModel<>();
    private final javax.swing.DefaultListModel<GitRepositoryModel.Stash> stashes = new javax.swing.DefaultListModel<>();
    private final JList<GitRepositoryModel.Worktree> worktreeList = new JList<>(worktrees);
    private final JList<GitRepositoryModel.Stash> stashList = new JList<>(stashes);
    private final JButton open = button("Open Worktree", this::openWorktree);
    private final JButton create = button("New Worktree…", this::newWorktree);
    private final JButton stash = button("Stash Changes…", this::stashChanges);
    private final JButton apply = button("Apply Stash", () -> applyStash(false));
    private final JButton refreshButton = button("Refresh", this::refresh);
    private JButton more;
    private final JMenuItem remove = FlatWorkbenchControls.menuItem("Remove Worktree…", this::removeWorktree);
    private final JMenuItem pop = FlatWorkbenchControls.menuItem("Pop Stash…", () -> applyStash(true));
    private final JMenuItem drop = FlatWorkbenchControls.menuItem("Drop Stash…", this::dropStash);
    private int activeJob = -1;
    private boolean available;

    static void showFor(Texteditor editor, Loader loader) {
        GitWorktreesPanel dialog = new GitWorktreesPanel(editor, loader);
        SourceControlPanel.open(editor, SourceControlPanel.Section.REPOSITORY, dialog);
        dialog.refresh();
    }

    private GitWorktreesPanel(Texteditor editor, Loader loader) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.loader = loader;
        int inset = WorkbenchStyle.px(12);
        setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        repository.putClientProperty("html.disable", true);
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        add(repository, BorderLayout.NORTH);
        add(content(), BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        worktreeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        stashList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        WorkbenchStyle.emptyText(worktreeList, "No worktrees");
        WorkbenchStyle.emptyText(stashList, "No stashes");
        var renderer = new javax.swing.DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focused) {
                putClientProperty("html.disable", true);
                super.getListCellRendererComponent(list, value, index, selected, focused);
                setBorder(BorderFactory.createEmptyBorder(WorkbenchStyle.px(5), WorkbenchStyle.px(8),
                    WorkbenchStyle.px(5), WorkbenchStyle.px(8)));
                if (value instanceof GitRepositoryModel.Worktree tree) {
                    String name = new java.io.File(tree.path()).getName();
                    String branch = tree.branch().isBlank() ? (tree.bare() ? "Bare" : "Detached HEAD")
                        : tree.branch().replaceFirst("^refs/heads/", "");
                    setText(GitChangesWorkbenchModel.safePath((name.isBlank() ? tree.path() : name) + " · " + branch));
                    setToolTipText(GitChangesWorkbenchModel.safePath(tree.path()));
                } else if (value instanceof GitRepositoryModel.Stash entry) {
                    setText(GitChangesWorkbenchModel.safePath(entry.subject().isBlank() ? entry.reference() : entry.subject()));
                    setToolTipText(GitChangesWorkbenchModel.safePath(entry.reference() + " · " + entry.createdAt()));
                }
                return this;
            }
        };
        worktreeList.setCellRenderer(renderer);
        stashList.setCellRenderer(renderer);
        worktreeList.setToolTipText("");
        stashList.setToolTipText("");
        worktreeList.addListSelectionListener(event -> updateActions());
        stashList.addListSelectionListener(event -> updateActions());
        updateActions();
        AccessibilitySupport.describe(worktreeList, "Git worktrees", "Main and linked Git worktrees for this repository.");
        AccessibilitySupport.describe(stashList, "Git stashes", "Saved local Git stash entries.");
    }

    private JSplitPane content() {
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
            section("Worktrees", worktreeList, create, open), section("Stashes", stashList, stash, apply));
        split.setResizeWeight(0.5);
        return split;
    }

    private JPanel section(String title, JList<?> list, JButton primary, JButton selectionAction) {
        var panel = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        var label = new JLabel(title);
        label.setLabelFor(list);
        panel.add(label, BorderLayout.NORTH);
        panel.add(new JScrollPane(list), BorderLayout.CENTER);
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, 4, 0)));
        actions.add(primary);
        actions.add(selectionAction);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel actions() {
        var footer = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        footer.add(state, BorderLayout.NORTH);
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 4, 0)));
        actions.add(refreshButton);
        more = FlatWorkbenchControls.more(remove, pop, drop);
        actions.add(more);
        footer.add(actions, BorderLayout.CENTER);
        return footer;
    }

    private void updateActions() {
        var worktree = worktreeList.getSelectedValue();
        boolean ready = available && activeJob < 0;
        refreshButton.setEnabled(activeJob < 0);
        create.setEnabled(ready);
        stash.setEnabled(ready);
        open.setVisible(worktree != null);
        open.setEnabled(ready && worktree != null);
        remove.setEnabled(ready && worktree != null && !worktree.main());
        boolean stashSelected = ready && stashList.getSelectedValue() != null;
        apply.setVisible(stashList.getSelectedValue() != null);
        apply.setEnabled(stashSelected);
        pop.setEnabled(stashSelected);
        drop.setEnabled(stashSelected);
        remove.setVisible(worktree != null && !worktree.main());
        pop.setVisible(stashList.getSelectedValue() != null);
        drop.setVisible(pop.isVisible());
        more.setVisible(remove.isVisible() || pop.isVisible());
        more.setEnabled(ready);
    }

    private void refresh() {
        if (activeJob >= 0) return;
        state.setText("Loading worktrees and stashes…");
        activeJob = editor.asyncJobService.submit("Git repository tools refresh", loader::load, (job, result, error) -> {
            if (!isDisplayable() || job.getId() != activeJob) return;
            activeJob = -1;
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null) {
                available = false;
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
                updateActions();
                return;
            }
            available = result.available();
            repository.setText(result.root().isBlank() ? "Repository unavailable" : GitChangesWorkbenchModel.safePath(result.root()));
            repository.setToolTipText(result.root());
            state.setText(result.detail());
            var selectedWorktree = worktreeList.getSelectedValue();
            var selectedStash = stashList.getSelectedValue();
            worktrees.clear(); worktrees.addAll(result.worktrees());
            stashes.clear(); stashes.addAll(result.stashes());
            if (selectedWorktree != null) worktreeList.setSelectedValue(selectedWorktree, true);
            if (selectedStash != null) stashList.setSelectedValue(selectedStash, true);
            updateActions();
        });
        updateActions();
    }

    private void openWorktree() {
        GitRepositoryModel.Worktree worktree = worktreeList.getSelectedValue();
        if (worktree == null) { state.setText("Select a worktree."); return; }
        state.setText(loader.openWorktree(worktree));
    }

    private void newWorktree() {
        JTextField path = FlatWorkbenchControls.textField(null);
        JTextField branch = FlatWorkbenchControls.textField(null);
        JCheckBox create = new JCheckBox("Create a new branch", true);
        JPanel form = new JPanel(new GridLayout(3, 2, 6, 6));
        form.add(new JLabel("New folder path:")); form.add(path);
        form.add(new JLabel("Branch name:")); form.add(branch);
        form.add(new JLabel()); form.add(create);
        if (JOptionPane.showConfirmDialog(this, form, "Create Git Worktree", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (!confirm("Create a linked worktree and " + (create.isSelected() ? "new branch" : "check out the selected branch") + "?")) return;
        run("Create worktree", token -> loader.createWorktree(path.getText(), branch.getText(), create.isSelected(), token));
    }

    private void removeWorktree() {
        GitRepositoryModel.Worktree worktree = worktreeList.getSelectedValue();
        if (worktree == null) { state.setText("Select a worktree."); return; }
        if (worktree.main()) { state.setText("The main worktree cannot be removed."); return; }
        if (!confirm("Remove linked worktree '" + worktree.path() + "'? Git will refuse an unclean worktree.")) return;
        run("Remove worktree", token -> loader.removeWorktree(worktree, token));
    }

    private void stashChanges() {
        String message = JOptionPane.showInputDialog(this, "Optional stash message. Untracked files are included:", "Stash Changes", JOptionPane.QUESTION_MESSAGE);
        if (message == null) return;
        if (!confirm("Create a stash and reset tracked/untracked working-tree changes?")) return;
        run("Create stash", token -> loader.stashPush(message, token));
    }

    private void applyStash(boolean pop) {
        GitRepositoryModel.Stash stash = stashList.getSelectedValue();
        if (stash == null) { state.setText("Select a stash."); return; }
        String action = pop ? "apply and remove" : "apply";
        if (!confirm("" + action + " " + stash.reference() + " to the working tree?")) return;
        run(pop ? "Pop stash" : "Apply stash", token -> loader.stashApply(stash, pop, token));
    }

    private void dropStash() {
        GitRepositoryModel.Stash stash = stashList.getSelectedValue();
        if (stash == null) { state.setText("Select a stash."); return; }
        if (!confirm("Permanently drop " + stash.reference() + "?")) return;
        run("Drop stash", token -> loader.stashDrop(stash, token));
    }

    private void run(String label, AsyncAction action) {
        if (activeJob >= 0) return;
        state.setText(label + "…");
        activeJob = editor.asyncJobService.submit(label, action::run, (job, result, error) -> {
            if (!isDisplayable() || job.getId() != activeJob) return;
            activeJob = -1;
            updateActions();
            state.setText(error == null ? (result == null ? job.getErrorMessage() : result) : error.getMessage());
            if (job.getStatus() == AsyncJobService.Status.SUCCEEDED && actionSucceeded(result)) {
                editor.refreshGitGutter();
                if (editor.toolWindowHost != null) editor.toolWindowHost.refresh(ToolWindowHost.Tab.GIT);
                refresh();
            }
        });
        updateActions();
    }

    private boolean confirm(String message) {
        return JOptionPane.showConfirmDialog(this, message, "Confirm Git Action", JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private static boolean actionSucceeded(String result) {
        return result != null && !result.startsWith("Git error:") && !result.startsWith("Not inside a Git repository")
            && !result.startsWith("Select ") && !result.startsWith("The main worktree") && !result.startsWith("Worktree ")
            && !result.startsWith("Invalid ") && !result.startsWith("Stash ");
    }

    private static JButton button(String text, Runnable action) { JButton button = FlatWorkbenchControls.button(text); button.addActionListener(event -> action.run()); return button; }
    @FunctionalInterface private interface AsyncAction { String run(AsyncJobService.JobToken token); }
}
