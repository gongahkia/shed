package shed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.Timer;

/**
 * One-step agent actions for the parts of Shed that raise what an agent may do: the allowed-commands list, workspace
 * folders, quitting, and language server setup. The agent drives them in view, and every step that widens its reach
 * (allowing a command, another folder, quitting, installing or configuring a server) is confirmed by the person in a
 * window agents can neither see nor press (PersonConfirmation). Removing an allowed command only narrows it, so that
 * needs no confirmation.
 */
final class AgentAdminActions extends AgentSteps {
    static final Set<String> COMMAND_OPS = Set.of("list", "add", "remove");
    static final Set<String> WORKSPACE_OPS = Set.of("list", "switch", "open", "add", "remove");
    static final Set<String> LANGUAGE_OPS = Set.of("list", "detect", "install", "remove", "configure");
    /** Time for the outcome to reach the agent before a step that ends its session. */
    private static final int SESSION_END_DELAY_MS = 1500;
    private static final long ANSWER_TIMEOUT_NS = 10L * 60 * 1_000_000_000L;
    private final List<String> found;
    private final String surface;

    private AgentAdminActions(Texteditor editor, String agent, boolean motion, String surface, List<String> found, Consumer<String> done) {
        super(editor, agent, motion, done);
        this.surface = surface;
        this.found = found;
    }

    @Override String surface() { return surface; }

    /** Checks the value for an action (commands, workspace, quit, language); returns the problem, or null. */
    static String problem(String action, Map<String, Object> value) {
        if (value == null) return "Missing value";
        switch (action) {
            case "commands" -> {
                if (!(value.get("op") instanceof String op) || !COMMAND_OPS.contains(op)) return "Use list, add or remove";
                if (op.equals("list")) return value.keySet().equals(Set.of("op")) ? null : "list takes no arguments";
                if (!Set.of("op", "argv", "directory").containsAll(value.keySet()) || argv(value) == null) return "Give the command's words, at most 64";
                if (value.containsKey("directory") && directory(value) == null) return "The folder must be inside the project";
            }
            case "workspace" -> {
                if (!(value.get("op") instanceof String op) || !WORKSPACE_OPS.contains(op)) return "Use list, switch, open, add or remove";
                if (op.equals("list")) return value.keySet().equals(Set.of("op")) ? null : "list takes no arguments";
                if (!value.keySet().equals(Set.of("op", "folder")) || !(value.get("folder") instanceof String folder) || folder.isBlank() || folder.length() > 4096 || folder.indexOf('\0') >= 0 || folder.contains("\n")) return "Give the folder";
                if ((op.equals("open") || op.equals("add")) && !Path.of(folder).isAbsolute()) return "Give the folder's full path";
            }
            case "quit" -> { if (!value.isEmpty()) return "quit takes no arguments"; }
            case "language" -> {
                if (!(value.get("op") instanceof String op) || !LANGUAGE_OPS.contains(op)) return "Use list, detect, install, remove or configure";
                if (op.equals("list")) return value.keySet().equals(Set.of("op")) ? null : "list takes no arguments";
                if (!(value.get("language") instanceof String language) || language.isBlank() || language.length() > 64) return "Give the language, such as java or .py";
                if (op.equals("configure")) {
                    if (!Set.of("op", "language", "command", "args").containsAll(value.keySet()) || !(value.get("command") instanceof String command) || command.isBlank() || command.length() > 4096 || command.contains("\n")) return "Give the server's executable";
                    if (value.containsKey("args") && (!(value.get("args") instanceof String args) || args.length() > 4096 || args.contains("\n"))) return "Arguments must be one line";
                } else if (!value.keySet().equals(Set.of("op", "language"))) return op + " takes only the language";
            }
            default -> { return "Unknown action"; }
        }
        return null;
    }

    private static List<String> argv(Map<String, Object> value) {
        var raw = MiniJson.asArray(value.get("argv"));
        if (raw == null || raw.isEmpty() || raw.size() > 64 || raw.stream().anyMatch(a -> !(a instanceof String s) || s.length() > 4096 || s.indexOf('\0') >= 0 || s.contains("\n"))) return null;
        if (((String) raw.getFirst()).isBlank()) return null;
        return raw.stream().map(String.class::cast).toList();
    }

    private static String directory(Map<String, Object> value) {
        if (!(value.getOrDefault("directory", ".") instanceof String raw) || raw.length() > 4096) return null;
        String text = raw.replace('\\', '/');
        if (text.startsWith("/") || text.contains("\0")) return null;
        Path normal = Path.of(text.isEmpty() ? "." : text).normalize();
        if (normal.startsWith("..")) return null;
        String result = normal.toString().replace('\\', '/');
        return result.isEmpty() ? "." : result;
    }

    static void run(Texteditor editor, String action, Map<String, Object> value, String agent, boolean motion, List<String> found, Consumer<String> done) {
        String problem = problem(action, value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        String surface = switch (action) { case "commands" -> "Allowed Agent Commands"; case "language" -> "Language Services"; default -> "Shed"; };
        var actions = new AgentAdminActions(editor, agent, motion, surface, found, done);
        String op = (String) value.getOrDefault("op", "quit");
        switch (action) {
            case "commands" -> actions.commands(op, value);
            case "workspace" -> actions.workspace(op, (String) value.get("folder"));
            case "quit" -> actions.quit();
            default -> actions.language(op, value);
        }
        actions.start();
    }

    /** Asks the person and waits for the answer; declining fails the run with a plain message. */
    private void askPerson(String heading, java.util.function.Supplier<String> detail, String note, String primary, String declined) {
        Boolean[] answer = {null};
        boolean[] asked = {false};
        then(() -> {
            if (!asked[0]) {
                asked[0] = true;
                presence.activity("waiting", 1);
                PersonConfirmation.ask(editor, agent, heading, detail.get(), note, primary, true, allowed -> answer[0] = allowed);
            }
            stepTimeout = ANSWER_TIMEOUT_NS;
            if (answer[0] == null) return false;
            if (!answer[0]) fail(declined);
            return true;
        });
    }

    // Allowed agent commands: shown in the person's own window, which agents cannot operate.
    private void commands(String op, Map<String, Object> value) {
        Path[] root = {null};
        then(() -> {
            root[0] = editor.workspaceController.activeRoot();
            if (root[0] == null) { fail("Select a workspace folder first"); return true; }
            AllowedAgentCommandsDialog.show(editor);
            return true;
        });
        pause(400);
        var list = editor.terminalController.agentCommandAllowList();
        if (op.equals("list")) {
            then(() -> {
                for (var entry : list.entries(root[0])) found.add(entry.display());
                notes.add(found.size() + " allowed command" + (found.size() == 1 ? "" : "s"));
                return true;
            });
            return;
        }
        var entry = new AgentCommandAllowList.Entry(argv(value), directory(value));
        if (op.equals("add")) {
            then(() -> { if (list.entries(root[0]).contains(entry)) { notes.add("Already allowed: " + entry.display()); steps.clear(); } return true; });
            askPerson("Always allow this command?", () -> "In " + (root[0].getFileName() == null ? root[0] : root[0].getFileName()) + (entry.directory().equals(".") ? "" : "/" + entry.directory()) + ":  " + String.join(" ", entry.argv()),
                "From now on " + agent + " and other agents can run exactly this command in this project without asking you. It is still typed visibly into a Shed terminal. Remove it any time from Tool Windows › Allowed Agent Commands….",
                "Always Allow", "The person did not allow this command");
            then(() -> {
                try { list.add(root[0], List.of(entry)); }
                catch (java.io.IOException failure) { fail(failure.getMessage() == null ? "Could not save the list" : failure.getMessage()); return true; }
                AllowedAgentCommandsDialog.reloadOpen();
                notes.add("Allowed: " + entry.display());
                return true;
            });
            return;
        }
        then(() -> {
            if (!list.entries(root[0]).contains(entry)) { fail("Not on the list: " + entry.display()); return true; }
            try { list.remove(root[0], entry); }
            catch (java.io.IOException failure) { fail(failure.getMessage() == null ? "Could not save the list" : failure.getMessage()); return true; }
            AllowedAgentCommandsDialog.reloadOpen();
            notes.add("Removed: " + entry.display());
            return true;
        });
    }

    // Workspace folders: changing them ends this agent session, since its approval covers one project.
    private void workspace(String op, String folder) {
        var folders = editor.workspaceController;
        point(() -> editor.fileExplorer instanceof javax.swing.JComponent explorer ? explorer : null, null);
        if (op.equals("list")) {
            then(() -> {
                for (var root : folders.roots()) found.add(root + (root.equals(folders.activeRoot()) ? " (active)" : ""));
                notes.add(found.size() + " workspace folder" + (found.size() == 1 ? "" : "s"));
                return true;
            });
            return;
        }
        Path[] target = {null};
        then(() -> {
            target[0] = resolveFolder(folders.roots(), folder, op);
            if (target[0] == null) fail(op.equals("open") || op.equals("add") ? "No folder at " + folder : "Not a workspace folder: " + folder + " (see shed ctl workspace list)");
            else if (op.equals("switch") && target[0].equals(folders.activeRoot())) { notes.add("Already active: " + target[0]); steps.clear(); }
            return true;
        });
        String heading = switch (op) { case "switch" -> "Switch to another workspace folder?"; case "open" -> "Open this folder?"; case "add" -> "Add this folder to the workspace?"; default -> "Remove this folder from the workspace?"; };
        askPerson(heading, () -> target[0].toString(),
            "This ends " + agent + "'s session here: your approval covers one project. " + agent + " can ask again to work in the new one. Files are not changed.",
            switch (op) { case "switch" -> "Switch"; case "open" -> "Open"; case "add" -> "Add"; default -> "Remove"; }, "The person did not allow this");
        then(() -> {
            notes.add(switch (op) { case "switch" -> "Switching to "; case "open" -> "Opening "; case "add" -> "Adding "; default -> "Removing "; } + target[0]
                + "; this session ends now. Run shed ctl attach to ask to work there.");
            var later = new Timer(SESSION_END_DELAY_MS, event -> {
                editor.takeBackAgentControl();
                editor.showMessage(switch (op) {
                    case "switch" -> folders.activateFolder(target[0], true);
                    case "open" -> folders.addFolder(target[0], true);
                    case "add" -> folders.addFolder(target[0], false);
                    default -> folders.removeFolder(target[0]);
                });
            });
            later.setRepeats(false);
            later.start();
            return true;
        });
    }

    static Path resolveFolder(List<Path> roots, String folder, String op) {
        if (op.equals("open") || op.equals("add")) {
            try {
                Path path = Path.of(folder);
                return path.isAbsolute() && Files.isDirectory(path) ? path.toRealPath() : null;
            } catch (java.io.IOException | RuntimeException invalid) { return null; }
        }
        for (Path root : roots) if (root.toString().equals(folder) || (root.getFileName() != null && root.getFileName().toString().equals(folder))) return root;
        return null;
    }

    private void quit() {
        askPerson("Quit Shed?", () -> "Shed closes, with its terminals, including the one " + agent + " runs in.",
            "Shed asks you about any unsaved files before it closes.", "Quit", "The person did not allow quitting");
        then(() -> {
            notes.add("Shed is quitting");
            var later = new Timer(SESSION_END_DELAY_MS, event -> { editor.takeBackAgentControl(); editor.handleQuit(false); });
            later.setRepeats(false);
            later.start();
            return true;
        });
    }

    // Language Services: the catalog page, Detect Local, Install / Update, Remove Managed and Configure….
    private void language(String op, Map<String, Object> value) {
        ManagedLanguageServicesPanel[] panel = {null};
        then(() -> {
            if (editor.toolWindowHost == null || (panel[0] = editor.toolWindowHost.agentLanguageCatalog()) == null) fail("Language Services are unavailable");
            return true;
        });
        await(() -> panel[0].isShowing());
        point(() -> panel[0].agentList(), null);
        if (op.equals("list")) {
            then(() -> { found.addAll(panel[0].agentEntries()); notes.add(found.size() + " language services"); return true; });
            return;
        }
        String language = (String) value.get("language");
        ManagedLanguageCatalog.Entry[] entry = {null};
        then(() -> {
            if (panel[0].agentBusy()) { fail("Language Services are busy; try again when the current job ends"); return true; }
            entry[0] = panel[0].agentSelect(language);
            if (entry[0] == null) fail("No language service for " + language + " (see shed ctl language list)");
            else if (op.equals("install") && !panel[0].agentInstallable(entry[0])) fail(entry[0].displayName() + " has no managed install; use configure with its executable");
            return true;
        });
        point(() -> panel[0].agentList(), list -> {
            int index = Math.max(0, panel[0].agentList().getSelectedIndex());
            return panel[0].agentList().getCellBounds(index, index);
        });
        if (op.equals("configure")) {
            String command = (String) value.get("command"), args = (String) value.getOrDefault("args", "");
            then(() -> { if (!panel[0].agentConfigurationShown()) panel[0].agentButton("configure").doClick(); return true; });
            point(() -> panel[0].agentCommand(), null);
            type(() -> panel[0].agentCommand(), command);
            point(() -> panel[0].agentArguments(), null);
            type(() -> panel[0].agentArguments(), args);
            askPerson("Run this language server?", () -> entry[0].displayName() + ":  " + command + (args.isBlank() ? "" : " " + args),
                "Shed will start this program for " + entry[0].displayName() + " files in this project.", "Save and Start", "The person did not allow this language server");
            press(panel, "save");
            then(() -> { String status = panel[0].agentStatus(); if (status.startsWith("Configuration saved")) notes.add(status); else fail(status); return true; });
            return;
        }
        // Detect runs at once; Install / Update and Remove Managed ask the person in their own window first.
        String[] before = {""};
        then(() -> { if (op.equals("remove") && !panel[0].agentConfigurationShown()) panel[0].agentButton("configure").doClick(); before[0] = panel[0].agentStatus(); return true; });
        press(panel, op);
        then(() -> {
            stepTimeout = AgentTestActions.RUN_TIMEOUT_NS;
            if (panel[0].agentBusy()) { presence.activity("running", 0.5); return false; }
            String status = panel[0].agentStatus();
            if (op.equals("install") && status.equals(before[0])) { fail("The person did not allow installing " + entry[0].displayName()); return true; }
            if (op.equals("remove") && status.equals(before[0])) { fail("The person did not allow removing " + entry[0].displayName()); return true; }
            if (status.toLowerCase(Locale.ROOT).contains("fail") || status.toLowerCase(Locale.ROOT).contains("error")) fail(status);
            else notes.add(status.isBlank() ? entry[0].displayName() + ": done" : status);
            return true;
        });
    }

    private void press(ManagedLanguageServicesPanel[] panel, String name) {
        point(() -> panel[0].agentButton(name), null);
        then(() -> {
            JButton button = panel[0].agentButton(name);
            if (!button.isShowing() || !button.isEnabled()) { fail(button.getText() + " is unavailable: " + panel[0].agentStatus()); return true; }
            button.doClick();
            return true;
        });
    }
}
