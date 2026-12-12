package shed;

import java.awt.Rectangle;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * One-step git operations for agents (stage, unstage, commit, branch, switch, fetch, pull), carried out the way a
 * person would in Source Control: the panel opens, the pointer moves to the row, field or button, text is typed and
 * the same buttons are pressed. Push is not offered; publishing commits stays with the person. Pull keeps its
 * confirmation, which the person answers. Merge and rebase conflicts are resolved on the Conflicts page: list them,
 * resolve a file by taking ours, theirs, or the file as the agent edited it, then continue. Aborting stays with the
 * person, because it throws work away.
 */
final class AgentGitActions extends AgentSteps {
    static final Set<String> OPERATIONS = Set.of("stage", "unstage", "commit", "branch", "switch", "fetch", "pull", "conflicts", "resolve", "continue");
    static final Set<String> SIDES = Set.of("ours", "theirs", "file");
    private static final long REMOTE_TIMEOUT_NS = 120_000_000_000L;

    private final List<String> found;
    private AgentGitActions(Texteditor editor, String agent, boolean motion, List<String> found, Consumer<String> done) { super(editor, agent, motion, done); this.found = found; }

    @Override String surface() { return "Source Control"; }

    /** Checks value for operation; returns the problem, or null. */
    static String problem(String operation, Map<String, Object> value) {
        if (!OPERATIONS.contains(operation) || value == null) return "Unknown git operation";
        switch (operation) {
            case "stage", "unstage" -> { if (!value.keySet().equals(Set.of("paths"))) return "Give the files to " + operation; var files = paths(value); if (files == null) return "Files must be project-relative paths"; if (files.isEmpty()) return "Give the files to " + operation; }
            case "commit" -> {
                if (!value.keySet().equals(Set.of("message", "paths")) || !(value.get("message") instanceof String message) || message.isBlank() || message.length() > 4096) return "A commit needs a message";
                if (paths(value) == null) return "Invalid file list";
            }
            case "branch", "switch" -> {
                if (!value.keySet().equals(Set.of("name")) || !(value.get("name") instanceof String name)) return "Give the branch name";
                String problem = TreeGitController.branchNameProblem(name);
                if (problem != null) return problem;
            }
            case "resolve" -> {
                if (!value.keySet().equals(Set.of("path", "side")) || !(value.get("side") instanceof String side) || !SIDES.contains(side)) return "Give the file and --side ours, theirs or file";
                if (!(value.get("path") instanceof String path) || paths(Map.of("paths", List.of(path))) == null) return "The file must be a project-relative path";
            }
            default -> { if (!value.isEmpty()) return operation + " takes no arguments"; }
        }
        return null;
    }

    private static List<String> paths(Map<String, Object> value) {
        var raw = MiniJson.asArray(value.get("paths"));
        if (raw == null || raw.size() > 64 || raw.stream().anyMatch(p -> !(p instanceof String s) || s.isBlank() || s.length() > 4096 || s.startsWith("/") || s.contains(".."))) return null;
        return raw.stream().map(String.class::cast).map(p -> p.replace('\\', '/')).toList();
    }

    static void run(Texteditor editor, String operation, Map<String, Object> value, String agent, boolean motion, List<String> found, Consumer<String> done) {
        String problem = problem(operation, value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        var actions = new AgentGitActions(editor, agent, motion, found, done);
        switch (operation) {
            case "stage", "unstage" -> { actions.workingCopy(); for (String path : paths(value)) actions.toggle(path, operation.equals("stage")); }
            case "commit" -> { actions.workingCopy(); for (String path : paths(value)) actions.toggle(path, true); actions.commit((String) value.get("message")); }
            case "branch", "switch" -> actions.branch((String) value.get("name"), operation.equals("branch"));
            case "conflicts" -> actions.conflicts();
            case "resolve" -> {
                String path = ((String) value.get("path")).replace('\\', '/');
                if (actions.resolve(path, (String) value.get("side"))) { actions.workingCopy(); actions.toggle(path, true); }
            }
            case "continue" -> actions.continueOperation();
            default -> actions.remote(operation.equals("fetch") ? GitHistoryModel.RemoteAction.FETCH : GitHistoryModel.RemoteAction.PULL);
        }
        actions.start();
    }

    // Working Copy: the changes table, Stage/Unstage, the commit field and Commit.
    private GitChangesToolPanel changes() { return editor.toolWindowHost == null ? null : editor.toolWindowHost.gitPanel(); }

    private void workingCopy() {
        then(() -> {
            if (editor.toolWindowHost == null) { fail("Source Control is unavailable"); return true; }
            SourceControlPanel.open(editor, SourceControlPanel.Section.WORKING_COPY, null);
            changes().agentShowWorkingCopy();
            return true;
        });
        await(() -> changes().agentReady());
        point(() -> changes().agentTable(), null);
    }

    private void toggle(String path, boolean stage) {
        String from = stage ? "Unstaged" : "Staged", to = stage ? "Staged" : "Unstaged";
        int[] row = {-1};
        then(() -> {
            var panel = changes();
            row[0] = panel.agentRow(path, from);
            if (row[0] < 0) {
                if (panel.agentRow(path, to) >= 0) notes.add(path + " already " + to.toLowerCase(Locale.ROOT));
                else fail("No " + from.toLowerCase(Locale.ROOT) + " change for " + path);
                return true;
            }
            panel.agentTable().setRowSelectionInterval(row[0], row[0]);
            return true;
        });
        {
            point(() -> row[0] < 0 ? null : changes().agentTable(), table -> ((JTable) table).getCellRect(row[0], 2, true));
            point(() -> row[0] < 0 ? null : changes().agentStageButton(), null);
            then(() -> {
                if (row[0] < 0) return true;
                var button = changes().agentStageButton();
                if (!button.isShowing() || !button.isEnabled()) { fail("Staging is unavailable; check that git.staging.enabled is on"); return true; }
                button.doClick();
                String result = changes().agentLastResult();
                if (result.startsWith("Agent repository action requires")) { fail(result); return true; }
                notes.add(result.isBlank() ? (stage ? "Staged " : "Unstaged ") + path : result);
                return true;
            });
            await(() -> changes().agentReady());
        }
    }

    private void commit(String message) {
        then(() -> {
            if (changes().agentPaths("Staged").isEmpty()) fail("Nothing is staged to commit");
            return true;
        });
        point(() -> changes().agentCommitField(), null);
        type(() -> changes().agentCommitField(), message);
        await(() -> changes().agentCommitButton().isEnabled());
        point(() -> changes().agentCommitButton(), null);
        then(() -> {
            changes().agentCommitButton().doClick();
            String result = changes().agentLastResult();
            if (!result.startsWith("Commit complete")) { fail(result.isBlank() ? "Commit failed" : result); return true; }
            notes.clear();
            notes.add(result);
            return true;
        });
        await(() -> changes().agentReady());
    }

    // Branches: the filter, the list, Switch to branch and New Branch….
    private GitBranchesPanel branches() {
        if (editor.toolWindowHost == null) return null;
        return editor.toolWindowHost.sourceControlPanel().page(SourceControlPanel.Section.BRANCHES) instanceof GitBranchesPanel panel ? panel : null;
    }

    private void branch(String name, boolean create) {
        GitBranchesPanel[] panel = {null};
        then(() -> {
            String opened = editor.treeGitController.showGitBranches(editor.resolveGitRoot());
            if (!opened.equals("Showing git branches")) { fail(opened); return true; }
            return true;
        });
        await(() -> (panel[0] = branches()) != null && panel[0].isShowing());
        if (create) {
            point(() -> panel[0].agentNewButton(), null);
            type(() -> panel[0].agentFilter(), name);
            then(() -> {
                String result = panel[0].create(name);
                if (!result.startsWith("Created")) fail(result); else notes.add(result);
                return true;
            });
            return;
        }
        point(() -> panel[0].agentFilter(), null);
        type(() -> panel[0].agentFilter(), name);
        then(() -> {
            if (name.equals(editor.gitBranch)) { notes.add("Already on " + name); steps.clear(); return true; }
            if (!panel[0].agentSelect(name)) fail("No local branch named " + name);
            return true;
        });
        point(() -> panel[0].agentList(), list -> {
            var view = (JList<?>) list;
            int index = Math.max(0, view.getSelectedIndex());
            return view.getCellBounds(index, index) == null ? new Rectangle(0, 0, view.getWidth(), view.getHeight()) : view.getCellBounds(index, index);
        });
        point(() -> panel[0].agentSwitchButton(), null);
        then(() -> {
            panel[0].agentSwitch();
            String result = panel[0].agentLastResult();
            if (!result.equals("Switch complete")) fail(result.isBlank() ? "Switch failed" : result); else notes.add("Switched to " + name);
            return true;
        });
    }

    // Conflicts: the unresolved files, the Resolution field, Apply Resolution and Continue.
    private GitConflictsPanel conflictsPanel() {
        if (editor.toolWindowHost == null) return null;
        return editor.toolWindowHost.sourceControlPanel().page(SourceControlPanel.Section.CONFLICTS) instanceof GitConflictsPanel panel ? panel : null;
    }

    private GitConflictsPanel[] openConflicts() {
        GitConflictsPanel[] panel = {null};
        GitConflictsPanel[] previous = {null};
        then(() -> {
            previous[0] = conflictsPanel();
            String opened = editor.treeGitController.showGitConflictResolutionDocument();
            if (!opened.equals("Git conflict resolution opened")) fail(opened);
            return true;
        });
        // Opening always builds a fresh page that loads the conflicts again.
        await(() -> (panel[0] = conflictsPanel()) != null && panel[0] != previous[0] && panel[0].isShowing() && panel[0].agentReady());
        return panel;
    }

    private static String describe(GitConflictsPanel panel) {
        var operation = panel.agentOperation();
        int count = panel.agentPaths().size();
        if (operation == null) return count == 0 ? "No merge or rebase in progress and no unresolved files" : count + " unresolved file" + (count == 1 ? "" : "s");
        return operation.label + " in progress · " + (count == 0 ? "all files resolved; run git continue" : count + " unresolved file" + (count == 1 ? "" : "s"));
    }

    private void conflicts() {
        var panel = openConflicts();
        point(() -> panel[0].agentList(), null);
        then(() -> {
            found.addAll(panel[0].agentPaths());
            notes.add(describe(panel[0]));
            return true;
        });
    }

    /** Queues the resolution; returns false only if it can tell now that nothing will be applied. */
    private boolean resolve(String path, String side) {
        var panel = openConflicts();
        then(() -> {
            var conflict = panel[0].agentSelect(path);
            if (conflict == null) { fail("No unresolved conflict in " + path + (panel[0].agentPaths().isEmpty() ? "" : "; unresolved: " + String.join(", ", panel[0].agentPaths()))); return true; }
            var chosen = side.equals("ours") ? conflict.ours() : side.equals("theirs") ? conflict.theirs() : null;
            if (chosen != null && !chosen.present()) fail("The " + side + " side has no content for " + path + " (the file was deleted there)");
            return true;
        });
        point(() -> panel[0].agentList(), list -> {
            var view = (JList<?>) list;
            int index = Math.max(0, view.getSelectedIndex());
            return view.getCellBounds(index, index);
        });
        if (!side.equals("file")) {
            String[] text = {null};
            then(() -> { var conflict = panel[0].agentList().getSelectedValue(); text[0] = side.equals("ours") ? conflict.ours().content() : conflict.theirs().content(); return true; });
            point(() -> panel[0].agentResult(), null);
            type(() -> panel[0].agentResult(), () -> text[0]);
        }
        point(() -> panel[0].agentApplyButton(), null);
        then(() -> {
            if (!panel[0].agentApplyButton().isEnabled()) { fail(panel[0].agentState()); return true; }
            panel[0].agentApply();
            return true;
        });
        await(() -> panel[0].agentReady());
        then(() -> {
            String state = panel[0].agentState();
            if (!state.startsWith("Resolution written")) fail(state);
            else notes.add("Resolved " + path + " with " + (side.equals("file") ? "the file as edited" : side));
            return true;
        });
        return true;
    }

    private void continueOperation() {
        var panel = openConflicts();
        then(() -> {
            if (panel[0].agentOperation() == null) { fail("No merge or rebase in progress"); return true; }
            if (!panel[0].agentPaths().isEmpty()) fail("Resolve these first: " + String.join(", ", panel[0].agentPaths()));
            return true;
        });
        point(() -> panel[0].agentContinueButton(), null);
        then(() -> { stepTimeout = REMOTE_TIMEOUT_NS; panel[0].agentContinue(); return true; });
        then(() -> {
            stepTimeout = REMOTE_TIMEOUT_NS;
            String result = panel[0].agentLastFinish();
            if (result.isBlank()) { presence.activity("running", 0.5); return false; }
            if (result.endsWith("continued.")) notes.add(result); else fail(result);
            return true;
        });
    }

    // Remotes: Fetch and Pull (fast-forward only), which asks the person first.
    private GitRemotesPanel remotes() {
        if (editor.toolWindowHost == null) return null;
        return editor.toolWindowHost.sourceControlPanel().page(SourceControlPanel.Section.REMOTES) instanceof GitRemotesPanel panel ? panel : null;
    }

    private void remote(GitHistoryModel.RemoteAction action) {
        GitRemotesPanel[] panel = {null};
        then(() -> {
            String opened = editor.treeGitController.showGitRemoteActionsDialog();
            if (opened != null && (opened.startsWith("Git history disabled") || opened.startsWith("Git documents disabled"))) { fail(opened); return true; }
            return true;
        });
        await(() -> (panel[0] = remotes()) != null && panel[0].isShowing() && panel[0].agentLoaded() && !panel[0].agentBusy());
        point(() -> panel[0].agentButton(action), null);
        then(() -> {
            var button = panel[0].agentButton(action);
            if (!button.isShowing() || !button.isEnabled()) { fail(panel[0].agentState().isBlank() ? action.label() + " is unavailable" : panel[0].agentState()); return true; }
            stepTimeout = REMOTE_TIMEOUT_NS;
            button.doClick();
            return true;
        });
        then(() -> {
            stepTimeout = REMOTE_TIMEOUT_NS;
            if (panel[0].agentBusy()) { presence.activity("running", 0.5); return false; }
            String state = panel[0].agentState();
            if (state.endsWith("completed.")) notes.add(state);
            else fail(state.isBlank() ? action.label() + " did not run" : state);
            return true;
        });
    }
}
