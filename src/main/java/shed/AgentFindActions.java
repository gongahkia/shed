package shed;

import java.awt.Window;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * Finding text and files for agents, done in Shed's own Search panel and file finder so the person sees the query
 * typed and the results appear. Results go back to the agent as "path:line:column: text" or project-relative paths.
 */
final class AgentFindActions extends AgentSteps {
    static final int MAX_RESULTS = 500;
    private final List<String> results;
    private final String what;

    private AgentFindActions(Texteditor editor, String agent, boolean motion, List<String> results, String what, Consumer<String> done) {
        super(editor, agent, motion, done);
        this.results = results;
        this.what = what;
    }

    @Override String surface() { return what; }

    /** Checks a search.text value; returns the problem, or null. */
    static String searchProblem(Map<String, Object> value) {
        if (value == null || !Set.of("query", "mode", "matchCase", "include", "exclude").containsAll(value.keySet())) return "Unknown search option";
        if (!(value.get("query") instanceof String query) || query.isEmpty() || query.length() > 1000 || query.indexOf('\n') >= 0) return "Give the text to find, on one line";
        if (value.containsKey("mode") && !Set.of("literal", "regex", "word").contains(value.get("mode"))) return "mode is literal, regex or word";
        if (value.containsKey("matchCase") && !(value.get("matchCase") instanceof Boolean)) return "matchCase is true or false";
        for (String key : List.of("include", "exclude")) if (value.containsKey(key) && !(value.get(key) instanceof String glob && glob.length() <= 1000)) return key + " is a glob such as src/**/*.java";
        if ("regex".equals(value.get("mode"))) {
            try { java.util.regex.Pattern.compile(query); } catch (java.util.regex.PatternSyntaxException invalid) { return "Invalid regular expression: " + invalid.getDescription(); }
        }
        return null;
    }

    /** Checks a files.find value; returns the problem, or null. */
    static String filesProblem(Map<String, Object> value) {
        if (value == null || !value.keySet().equals(Set.of("pattern"))) return "Give a file name or glob";
        if (!(value.get("pattern") instanceof String pattern) || pattern.isBlank() || pattern.length() > 1000 || pattern.indexOf('\n') >= 0) return "Give a file name or glob";
        if (glob(pattern)) {
            if (pattern.startsWith("/") || pattern.contains("..")) return "Globs are project-relative";
            try { FileSystems.getDefault().getPathMatcher("glob:" + pattern); } catch (RuntimeException invalid) { return "Invalid glob"; }
        }
        return null;
    }

    static boolean glob(String pattern) { return pattern.chars().anyMatch(c -> c == '*' || c == '?' || c == '[' || c == '{') || pattern.contains("/"); }

    /** Whether relative (a project path with '/') matches glob; a glob without '/' also matches file names anywhere. */
    static boolean matches(String glob, String relative) {
        var matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
        Path path = Path.of(relative);
        if (matcher.matches(path)) return true;
        return !glob.contains("/") && path.getFileName() != null && matcher.matches(path.getFileName());
    }

    /** Text search in the Search panel. */
    static void search(Texteditor editor, Map<String, Object> value, String agent, boolean motion, List<String> results, Consumer<String> done) {
        String problem = searchProblem(value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        var find = new AgentFindActions(editor, agent, motion, results, "Search", done);
        find.text((String) value.get("query"), (String) value.getOrDefault("mode", "literal"), !Boolean.FALSE.equals(value.get("matchCase")),
            (String) value.getOrDefault("include", ""), (String) value.getOrDefault("exclude", ""));
        find.start();
    }

    /** File finding: a glob lists matching project files and shows their folder; a name is typed into the file finder. */
    static void files(Texteditor editor, Map<String, Object> value, String agent, boolean motion, List<String> results, Consumer<String> done) {
        String problem = filesProblem(value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        String pattern = (String) value.get("pattern");
        var find = new AgentFindActions(editor, agent, motion, results, "File finder", done);
        if (glob(pattern)) find.globFiles(pattern); else find.namedFiles(pattern);
        find.start();
    }

    private WorkspaceSearchPanel panel() { return editor.toolWindowHost == null ? null : editor.toolWindowHost.searchPanel(); }

    private void text(String query, String mode, boolean caseSensitive, String include, String exclude) {
        long[] version = {-1};
        then(() -> {
            if (editor.toolWindowHost == null) { fail("Search is unavailable"); return true; }
            editor.showToolWindow(ToolWindowHost.Tab.SEARCH);
            results.clear();
            return true;
        });
        await(() -> panel() != null && panel().agentQuery().isShowing());
        then(() -> { panel().agentOptions(caseSensitive, mode.equals("regex"), mode.equals("word")); return true; });
        if (!include.isEmpty() || !exclude.isEmpty()) {
            then(() -> { panel().agentShowFilters(); return true; });
            if (!include.isEmpty()) { point(() -> panel().agentInclude(), null); type(() -> panel().agentInclude(), include); }
            if (!exclude.isEmpty()) { point(() -> panel().agentExclude(), null); type(() -> panel().agentExclude(), exclude); }
        }
        point(() -> panel().agentQuery(), null);
        type(() -> panel().agentQuery(), query);
        then(() -> {
            version[0] = editor.paletteController.workspaceSearch().snapshot().version();
            panel().agentSearch();
            return true;
        });
        then(() -> {
            var snapshot = editor.paletteController.workspaceSearch().snapshot();
            if (snapshot.running() || snapshot.version() == version[0]) { presence.activity("reading", 0.5); return false; }
            Path root = editor.workspaceController.activeRoot();
            for (var match : snapshot.matches()) {
                if (results.size() >= MAX_RESULTS) break;
                results.add(AgentUiTarget.bounded(relative(root, match.filePath()) + ":" + match.line() + ":" + match.column() + ": " + match.preview().strip(), 256));
            }
            int count = snapshot.matches().size();
            notes.add(count == 0 ? "No matches" : count + (count == 1 ? " match" : " matches") + (snapshot.status() != null && snapshot.status().contains("limit") ? " (result limit reached; narrow the search)" : ""));
            return true;
        });
        point(() -> panel().agentResults(), list -> {
            var view = (JList<?>) list;
            return view.getModel().getSize() == 0 ? null : view.getCellBounds(0, 0);
        });
    }

    private void globFiles(String pattern) {
        Path root = editor.workspaceController.activeRoot();
        boolean[] scanned = {false};
        List<String> found = new ArrayList<>();
        int[] total = {0};
        then(() -> {
            if (root == null) { fail("Select a workspace folder first"); return true; }
            editor.asyncJobService.submit("Agent file search", token -> editor.treeGitController.agentProjectFiles(root, 20_000, token::isCancelled), (job, files, error) -> {
                if (error == null && files != null) for (String file : files) if (matches(pattern, file)) { total[0]++; if (found.size() < MAX_RESULTS) found.add(file); }
                scanned[0] = true;
            });
            return true;
        });
        then(() -> { presence.activity("reading", 0.5); return scanned[0]; });
        then(() -> {
            results.clear();
            results.addAll(found);
            notes.add(total[0] == 0 ? "No files match " + pattern : total[0] + (total[0] == 1 ? " file" : " files") + (total[0] > found.size() ? " (first " + found.size() + " listed)" : ""));
            // Show the folder the glob starts in, as a person would look there in the Explorer.
            String folder = literalFolder(pattern);
            if (editor.fileExplorer != null && editor.fileExplorer.isShowing())
                editor.fileExplorer.reveal(folder.isEmpty() ? root.toFile() : WorkspacePaths.resolve(root, folder).toFile(),
                    row -> presence.glideTo(editor.fileExplorer.tree(), new java.awt.Point((int) row.getCenterX(), (int) row.getCenterY()), agent, motion, "reading"));
            return true;
        });
        pause(500);
    }

    /** The folder before a glob's first wildcard, such as src/main for src/main/**&#47;*.java. */
    static String literalFolder(String glob) {
        var parts = new ArrayList<String>();
        for (String part : glob.split("/")) {
            if (part.chars().anyMatch(c -> c == '*' || c == '?' || c == '[' || c == '{')) break;
            parts.add(part);
        }
        if (parts.size() == glob.split("/").length && !parts.isEmpty()) parts.removeLast();
        return String.join("/", parts);
    }

    private void namedFiles(String name) {
        Path root = editor.workspaceController.activeRoot();
        JDialog[] picker = {null};
        then(() -> {
            if (root == null) { fail("Select a workspace folder first"); return true; }
            editor.showMessage(editor.treeGitController.showAgentFileFinder(root, () -> true));
            return true;
        });
        await(() -> (picker[0] = finder()) != null);
        point(() -> named(picker[0], "picker.query"), null);
        type(() -> (javax.swing.text.JTextComponent) named(picker[0], "picker.query"), name);
        pause(350);
        then(() -> {
            if (!(named(picker[0], "picker.results") instanceof JList<?> list)) { fail("The file finder has no results list"); return true; }
            results.clear();
            for (int i = 0; i < list.getModel().getSize() && results.size() < MAX_RESULTS; i++) results.add(String.valueOf(list.getModel().getElementAt(i)));
            notes.add(results.isEmpty() ? "No files match " + name : results.size() + (results.size() == 1 ? " file" : " files"));
            return true;
        });
        point(() -> named(picker[0], "picker.results"), list -> {
            var view = (JList<?>) list;
            return view.getModel().getSize() == 0 ? null : view.getCellBounds(0, 0);
        });
        then(() -> { picker[0].setVisible(false); picker[0].dispose(); return true; });
    }

    @Override void finished(String error) {
        if (error == null) return;
        var open = finder();
        if (open != null) { open.setVisible(false); open.dispose(); }
    }

    private JDialog finder() {
        for (Window window : editor.getOwnedWindows())
            if (window instanceof JDialog dialog && dialog.isShowing() && "picker.find-file".equals(dialog.getName())) return dialog;
        return null;
    }

    private static JComponent named(java.awt.Container parent, String name) {
        if (parent == null) return null;
        for (var child : parent.getComponents()) {
            if (child instanceof JComponent component && name.equals(component.getName())) return component;
            if (child instanceof java.awt.Container container) { var found = named(container, name); if (found != null) return found; }
        }
        return null;
    }

    private static String relative(Path root, String file) {
        if (root == null) return file;
        try { var path = Path.of(file); return path.startsWith(root) ? root.relativize(path).toString().replace('\\', '/') : file; }
        catch (RuntimeException invalid) { return file; }
    }
}
