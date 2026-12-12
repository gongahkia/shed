package shed;

import java.awt.Window;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * Go to definition and find references for agents, through the language server as a person uses them: the caret
 * moves to the symbol, the editor jumps or the References list opens, and the agent is told where things are as
 * "path:line:column" (1-based).
 */
final class AgentSymbolActions extends AgentSteps {
    private static final long ANSWER_NS = 12_000_000_000L;
    private final List<String> results;

    private AgentSymbolActions(Texteditor editor, String agent, boolean motion, List<String> results, Consumer<String> done) {
        super(editor, agent, motion, done);
        this.results = results;
    }

    @Override String surface() { return "The language server"; }

    /** Value: {} for the symbol at the caret, or {"line":n,"column":n} (1-based) in the active file. */
    static String problem(Map<String, Object> value) {
        if (value == null || !(value.isEmpty() || value.keySet().equals(Set.of("line", "column")))) return "Give line and column, or nothing for the caret";
        if (!value.isEmpty() && !(value.get("line") instanceof Long line && line >= 1 && value.get("column") instanceof Long column && column >= 1)) return "line and column start at 1";
        return null;
    }

    static void run(Texteditor editor, boolean references, Map<String, Object> value, String agent, boolean motion, List<String> results, Consumer<String> done) {
        String problem = problem(value);
        if (problem != null) { done.accept("Error: " + problem); return; }
        var actions = new AgentSymbolActions(editor, agent, motion, results, done);
        if (!value.isEmpty()) actions.caret(((Long) value.get("line")).intValue(), ((Long) value.get("column")).intValue());
        if (references) actions.references(); else actions.definition();
        actions.start();
    }

    private JTextArea area() {
        var pane = editor.getActivePane();
        return pane == null || pane.isDisposed() || pane.getTerminalPane() != null ? null : pane.getTextArea();
    }

    /** Moves the caret to line:column the way a click there would, with the pointer on it. */
    private void caret(int line, int column) {
        int[] offset = {-1};
        then(() -> {
            var area = area();
            if (area == null) { fail("Open a source file first"); return true; }
            if (line > area.getLineCount()) { fail("The file has " + area.getLineCount() + " lines"); return true; }
            try {
                int start = area.getLineStartOffset(line - 1), end = area.getLineEndOffset(line - 1);
                offset[0] = Math.min(start + column - 1, Math.max(start, end - (line < area.getLineCount() ? 1 : 0)));
            } catch (javax.swing.text.BadLocationException invalid) { fail("No such position"); }
            return true;
        });
        point(this::area, area -> {
            try { var view = ((JTextArea) area).modelToView2D(offset[0]); return view == null ? null : view.getBounds(); }
            catch (javax.swing.text.BadLocationException invalid) { return null; }
        });
        then(() -> { area().setCaretPosition(offset[0]); return true; });
    }

    private String position() {
        var buffer = editor.getCurrentBuffer();
        var area = area();
        if (buffer == null || buffer.getFile() == null || area == null) return null;
        try {
            int caret = area.getCaretPosition(), line = area.getLineOfOffset(caret);
            return relative(buffer.getFile().toPath()) + ":" + (line + 1) + ":" + (caret - area.getLineStartOffset(line) + 1);
        } catch (javax.swing.text.BadLocationException invalid) { return null; }
    }

    private void definition() {
        String[] before = {null};
        long[] until = {0};
        then(() -> {
            before[0] = position();
            String message = editor.lspGoToDefinition();
            if (message != null && (message.startsWith("LSP unavailable") || message.contains("requires") || message.contains("not supported") || message.contains("failed"))) { fail(message); return true; }
            until[0] = System.nanoTime() + ANSWER_NS;
            return true;
        });
        then(() -> {
            String now = position();
            if (now != null && !now.equals(before[0])) { results.clear(); results.add(now); notes.add("Definition at " + now); return true; }
            if (System.nanoTime() > until[0]) { notes.add("No definition found"); return true; }
            presence.activity("reading", 0.5);
            return false;
        });
        point(this::area, area -> {
            try { var view = ((JTextArea) area).modelToView2D(((JTextArea) area).getCaretPosition()); return view == null ? null : view.getBounds(); }
            catch (javax.swing.text.BadLocationException invalid) { return null; }
        });
    }

    private void references() {
        long[] until = {0};
        JDialog[] popup = {null};
        then(() -> {
            String message = editor.lspReferences();
            if (message != null && (message.startsWith("LSP unavailable") || message.contains("requires") || message.contains("not supported") || message.contains("failed"))) { fail(message); return true; }
            until[0] = System.nanoTime() + ANSWER_NS;
            return true;
        });
        then(() -> {
            popup[0] = referencesPopup();
            if (popup[0] != null) {
                results.clear();
                for (var entry : editor.quickfixService.entries()) {
                    if (!"lsp".equals(entry.getSource()) || results.size() >= AgentFindActions.MAX_RESULTS) continue;
                    results.add(AgentUiTarget.bounded(relative(java.nio.file.Path.of(entry.getFilePath())) + ":" + entry.getLine() + ":" + entry.getColumn() + ": " + Objects.toString(entry.getMessage(), "").strip(), 256));
                }
                notes.add(results.size() + (results.size() == 1 ? " reference" : " references"));
                return true;
            }
            if (System.nanoTime() > until[0]) { results.clear(); notes.add("No references found"); return true; }
            presence.activity("reading", 0.5);
            return false;
        });
        point(() -> popup[0] == null ? null : popup[0].getRootPane(), null);
        pause(500);
        then(() -> { if (popup[0] != null) popup[0].dispose(); return true; });
    }

    @Override void finished(String error) {
        if (error == null) return;
        var open = referencesPopup();
        if (open != null) open.dispose();
    }

    private JDialog referencesPopup() {
        for (Window window : editor.getOwnedWindows())
            if (window instanceof WorkbenchTablePopup popup && popup.isShowing() && popup.getTitle() != null && popup.getTitle().toLowerCase(Locale.ROOT).contains("reference")) return popup;
        return null;
    }

    private String relative(java.nio.file.Path file) {
        var root = editor.workspaceController.activeRoot();
        var path = file.toAbsolutePath().normalize();
        return root != null && path.startsWith(root) ? root.relativize(path).toString().replace('\\', '/') : path.toString();
    }
}
