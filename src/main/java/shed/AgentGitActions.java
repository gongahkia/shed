package shed;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.Timer;

/**
 * One-step git operations for agents (stage, unstage, commit, branch, switch, fetch, pull), carried out the way a
 * person would in Source Control: the panel opens, the pointer moves to the row, field or button, text is typed and
 * the same buttons are pressed. Push is not offered; publishing commits stays with the person. Pull keeps its
 * confirmation, which the person answers.
 */
final class AgentGitActions {
    static final Set<String> OPERATIONS = Set.of("stage", "unstage", "commit", "branch", "switch", "fetch", "pull");
    private static final long STEP_TIMEOUT_NS = 15_000_000_000L, REMOTE_TIMEOUT_NS = 120_000_000_000L;
    /** One step; called repeatedly until it returns true. */
    private interface Step { boolean run(); }

    private final Texteditor editor;
    private final AgentUiPresentation presence;
    private final String agent;
    private final boolean motion;
    private final Consumer<String> done;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final List<String> notes = new ArrayList<>();
    private Timer timer;
    private long stepStarted, stepTimeout = STEP_TIMEOUT_NS;
    private boolean inStep, finished;
    private String failure;

    private AgentGitActions(Texteditor editor, String agent, boolean motion, Consumer<String> done) {
        this.editor = editor; this.presence = editor.agentPresence(); this.agent = agent; this.motion = motion; this.done = done;
    }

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
            default -> { if (!value.isEmpty()) return operation + " takes no arguments"; }
        }
        return null;
    }

    private static List<String> paths(Map<String, Object> value) {
        var raw = MiniJson.asArray(value.get("paths"));
        if (raw == null || raw.size() > 64 || raw.stream().anyMatch(p -> !(p instanceof String s) || s.isBlank() || s.length() > 4096 || s.startsWith("/") || s.contains(".."))) return null;
        return raw.stream().map(String.class::cast).map(p -> p.replace('\\', '/')).toList();
    }

    static void run(Texteditor editor, String operation, Map<String, Object> value, String agent, boolean motion, Consumer<String> done) {
        String problem = problem(operation, value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        var actions = new AgentGitActions(editor, agent, motion, done);
        switch (operation) {
            case "stage", "unstage" -> { actions.workingCopy(); for (String path : paths(value)) actions.toggle(path, operation.equals("stage")); }
            case "commit" -> { actions.workingCopy(); for (String path : paths(value)) actions.toggle(path, true); actions.commit((String) value.get("message")); }
            case "branch", "switch" -> actions.branch((String) value.get("name"), operation.equals("branch"));
            default -> actions.remote(operation.equals("fetch") ? GitHistoryModel.RemoteAction.FETCH : GitHistoryModel.RemoteAction.PULL);
        }
        actions.start();
    }

    private void start() {
        timer = new Timer(motion ? 40 : 1, event -> tick());
        stepStarted = System.nanoTime();
        timer.start();
    }

    private void tick() {
        if (finished || inStep) return; // a modal confirmation can run nested events; never re-enter a step
        if (steps.isEmpty()) { finish(null); return; }
        if (System.nanoTime() - stepStarted > stepTimeout) { finish("Error: Source Control did not respond in time"); return; }
        boolean complete;
        inStep = true;
        try { complete = steps.peek().run(); }
        catch (RuntimeException error) { failure = "Error: " + (error.getMessage() == null ? "git operation failed" : error.getMessage()); complete = true; }
        finally { inStep = false; }
        if (failure != null) { finish(failure); return; }
        if (complete) { steps.poll(); stepStarted = System.nanoTime(); stepTimeout = STEP_TIMEOUT_NS; }
    }

    private void finish(String error) {
        if (finished) return;
        finished = true;
        if (timer != null) timer.stop();
        presence.settle();
        done.accept(error != null ? error : notes.isEmpty() ? "Done" : String.join("; ", notes));
    }

    private void fail(String text) { failure = "Error: " + text; }
    private void then(Step step) { steps.add(step); }
    /** Waits for condition, then moves on. */
    private void await(BooleanSupplier condition) { then(condition::getAsBoolean); }
    private void pause(long millis) {
        long[] until = {-1};
        then(() -> { if (!motion) return true; if (until[0] < 0) until[0] = System.nanoTime() + millis * 1_000_000L; return System.nanoTime() >= until[0]; });
    }
    private void point(java.util.function.Supplier<JComponent> component, java.util.function.Function<JComponent, Rectangle> area) {
        then(() -> {
            var target = component.get();
            if (target == null || !target.isShowing()) return true;
            var bounds = area == null ? new Rectangle(0, 0, target.getWidth(), target.getHeight()) : area.apply(target);
            target.scrollRectToVisible(bounds);
            presence.glideTo(target, new Point((int) bounds.getCenterX(), (int) bounds.getCenterY()), agent, motion, "writing");
            return true;
        });
        pause(420);
    }
    private void type(java.util.function.Supplier<JTextField> field, String text) {
        int[] typed = {-1};
        then(() -> {
            var target = field.get();
            if (target == null) { fail("The field is unavailable"); return true; }
            if (typed[0] < 0) { target.requestFocusInWindow(); target.setText(""); typed[0] = 0; }
            int next = motion ? Math.min(text.length(), typed[0] + Math.max(1, text.length() / 60)) : text.length();
            if (next < text.length() && Character.isLowSurrogate(text.charAt(next))) next++;
            typed[0] = next;
            target.setText(text.substring(0, next));
            presence.frame(1, true);
            presence.activity("writing", text.isEmpty() ? 1 : next / (double) text.length());
            return next >= text.length();
        });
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
