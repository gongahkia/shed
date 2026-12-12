package shed;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/**
 * One-step test runs for agents, done in the Tests panel as a person would: list the tests Shed found, run all or some
 * of them, or rerun the failed ones, then report each test's outcome. Running tests runs project code, so this needs
 * the session's "run tasks, tests and debugging" permission, the same as pressing Run in the panel.
 */
final class AgentTestActions extends AgentSteps {
    static final Set<String> MODES = Set.of("list", "run", "failed");
    /** Longest a test run may take before the agent is told to check the panel. */
    static final long RUN_TIMEOUT_NS = 30L * 60 * 1_000_000_000L;
    private final List<String> found;

    private AgentTestActions(Texteditor editor, String agent, boolean motion, List<String> found, Consumer<String> done) { super(editor, agent, motion, done); this.found = found; }

    @Override String surface() { return "Tests"; }

    /** Value {"mode":"list"|"run"|"failed","ids":[...]}; ids only with run. Returns the problem, or null. */
    static String problem(Map<String, Object> value) {
        if (value == null || !Set.of("mode", "ids").containsAll(value.keySet()) || !(value.get("mode") instanceof String mode) || !MODES.contains(mode)) return "Use list, run or failed";
        if (!value.containsKey("ids")) return null;
        if (!mode.equals("run")) return "Only run takes test ids";
        var ids = MiniJson.asArray(value.get("ids"));
        if (ids == null || ids.isEmpty() || ids.size() > 64 || ids.stream().anyMatch(id -> !(id instanceof String text) || text.isBlank() || text.length() > 1024 || text.contains("\n"))) return "Give up to 64 test ids";
        return null;
    }

    static void run(Texteditor editor, Map<String, Object> value, String agent, boolean motion, List<String> found, Consumer<String> done) {
        String problem = problem(value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        String mode = (String) value.get("mode");
        List<String> ids = value.containsKey("ids") ? MiniJson.asArray(value.get("ids")).stream().map(String.class::cast).toList() : List.of();
        var actions = new AgentTestActions(editor, agent, motion, found, done);
        actions.steps(mode, ids);
        actions.start();
    }

    private TestController tests() { return editor.testController; }

    private void steps(String mode, List<String> ids) {
        Path[] root = {null};
        then(() -> {
            if (tests() == null) { fail("Tests are unavailable"); return true; }
            root[0] = tests().selectedRoot();
            editor.showToolWindow(ToolWindowHost.Tab.TESTS);
            if (mode.equals("list") || tests().snapshot(root[0]).adapters().isEmpty()) tests().refresh(root[0]);
            return true;
        });
        idle(root);
        point(() -> editor.toolWindowHost == null ? null : editor.toolWindowHost.agentSurfaces().get(ToolWindowHost.Tab.TESTS), null);
        if (mode.equals("list")) {
            then(() -> {
                var snapshot = tests().snapshot(root[0]);
                if (snapshot.adapters().isEmpty()) { fail(noRunner(snapshot)); return true; }
                for (var test : snapshot.tests()) found.add(line(test));
                notes.add(snapshot.tests().size() + " test" + (snapshot.tests().size() == 1 ? "" : "s") + " found by " + String.join(", ", snapshot.adapters().stream().map(TestService.AdapterSpec::id).toList()));
                return true;
            });
            return;
        }
        then(() -> {
            var snapshot = tests().snapshot(root[0]);
            if (snapshot.adapters().isEmpty()) { fail(noRunner(snapshot)); return true; }
            if (mode.equals("failed")) {
                String started = tests().rerunFailed(root[0]);
                if (!started.equals("Failed tests requested")) fail(started);
            } else if (ids.isEmpty()) {
                String started = tests().runAll(root[0]);
                if (!started.startsWith("Test run requested")) fail(started);
            } else {
                for (String id : ids) {
                    String started = tests().handle("run " + id);
                    if (!started.equals("Test run requested")) { fail(started); return true; }
                }
            }
            return true;
        });
        // Give the run a moment to register its jobs, then wait for all of them.
        pause(300);
        idle(root);
        then(() -> {
            var snapshot = tests().snapshot(root[0]);
            var chosen = new HashSet<>(ids);
            int passed = 0, failed = 0, skipped = 0, other = 0;
            var failing = new ArrayList<String>();
            for (var test : snapshot.tests()) {
                if (!chosen.isEmpty() && !chosen.contains(test.id())) continue;
                switch (test.status()) {
                    case PASSED -> passed++;
                    case SKIPPED -> skipped++;
                    case FAILED, ERRORED -> { failed++; failing.add(line(test)); }
                    default -> other++;
                }
            }
            found.addAll(failing);
            notes.add(passed + " passed, " + failed + " failed" + (skipped > 0 ? ", " + skipped + " skipped" : "") + (other > 0 ? ", " + other + " not run" : ""));
            String output = firstLines(snapshot.output());
            if (failed > 0 && !output.isBlank()) notes.add(output);
            return true;
        });
    }

    /** Waits until the Tests panel has no running job, allowing for long runs. */
    private void idle(Path[] root) {
        then(() -> {
            stepTimeout = RUN_TIMEOUT_NS;
            if (tests().snapshot(root[0]).runningJobs() == 0) return true;
            presence.activity("running", 0.5);
            return false;
        });
    }

    private static String noRunner(TestController.Snapshot snapshot) {
        return "No test runner found for this project" + (snapshot.diagnostics().isEmpty() ? "" : ": " + snapshot.diagnostics().getFirst());
    }

    private static String line(TestService.TestCase test) {
        String status = test.status().name().toLowerCase(Locale.ROOT);
        String where = test.file() == null ? "" : " " + test.file().getFileName() + (test.line() > 0 ? ":" + test.line() : "");
        String output = test.status().failed() ? firstLines(test.output()) : "";
        return status + " " + test.id() + where + (output.isBlank() ? "" : " — " + output);
    }

    private static String firstLines(String text) {
        if (text == null) return "";
        var lines = text.lines().map(String::strip).filter(line -> !line.isEmpty()).limit(3).toList();
        String joined = String.join(" / ", lines);
        return joined.length() > 400 ? joined.substring(0, 400) + "…" : joined;
    }
}
