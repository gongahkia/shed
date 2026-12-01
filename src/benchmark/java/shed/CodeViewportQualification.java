package shed;

import java.awt.Color;
import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

/** Actual private-display code scrolling, edit and undo qualification on either revision. */
public final class CodeViewportQualification {
    private record Span(int start, int end, Color color) { }

    private static <T> T edt(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void waitFor(Callable<Boolean> ready, String operation) throws Exception {
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (!edt(ready)) {
            if (System.nanoTime() > deadline) throw new AssertionError(operation + " convergence timed out");
            Thread.sleep(5);
        }
    }

    private static void reveal(Texteditor editor, int offset) throws Exception {
        editor.writingArea.setCaretPosition(offset);
        var bounds = editor.writingArea.modelToView2D(offset);
        editor.writingArea.scrollRectToVisible(new Rectangle((int) bounds.getX(), (int) bounds.getY(), 20, 40));
    }

    private static Color color(ConfigManager config, GrammarHighlightService.Scope scope) {
        return switch (scope) {
            case KEYWORD -> config.getSyntaxKeywordColor();
            case STRING -> config.getSyntaxStringColor();
            case COMMENT -> config.getSyntaxCommentColor();
            case NUMBER -> config.getSyntaxNumberColor();
            case TYPE -> config.getSyntaxTypeColor();
            case FUNCTION -> config.getSyntaxFunctionColor();
            case CONSTANT -> config.getSyntaxConstantColor();
            case ANNOTATION -> config.getSyntaxAnnotationColor();
        };
    }

    private static List<Span> oracle(FileBuffer buffer, ConfigManager config, String text, int start) {
        // Use the whole-file, line-by-line scanner with a fresh cache for each revision.
        return new GrammarHighlightService().highlight(buffer, text, FileType.JAVA).stream()
            .filter(token -> token.start() >= start)
            .map(token -> new Span(token.start(), token.end(), color(config, token.scope())))
            .filter(span -> span.color() != null).toList();
    }

    private static double timeColors(Texteditor editor, String operation, int start, List<Span> expected,
                                     Callable<Void> action) throws Exception {
        long began = System.nanoTime();
        edt(action);
        waitFor(() -> {
            var actual = editor.syntaxUiController.currentSyntaxSpans(editor.writingArea).stream().filter(span -> span.start >= start)
                .map(span -> new Span(span.start, span.end, span.color)).toList();
            if (!actual.equals(expected)) return false;
            editor.writingArea.paintImmediately(editor.writingArea.getVisibleRect());
            return true;
        }, operation);
        return (System.nanoTime() - began) / 1e6;
    }

    public static void main(String[] args) throws Exception {
        var editor = edt(() -> new Texteditor(new String[]{Path.of(args[0]).toRealPath().toString()}));
        try {
            waitFor(() -> !editor.stagedStartupPending && editor.getCurrentBuffer().hasFilePath(), "startup");
            FileBuffer buffer = edt(editor::getCurrentBuffer);
            String original = edt(buffer::getContent);
            int target = original.lastIndexOf("class Widget");
            if (target < 0) throw new AssertionError("invalid fixture");
            var originalSpans = oracle(buffer, editor.configManager, original, target);
            var editedSpans = oracle(buffer, editor.configManager, "/*\n" + original, target + 3);
            var burstSpans = oracle(buffer, editor.configManager, "  " + original, target + 2);
            var timings = new LinkedHashMap<String, Double>();
            if (args.length > 1) Thread.sleep(1500);
            timings.put("deep_jump_ms", timeColors(editor, "deep jump", target, originalSpans,
                () -> { reveal(editor, target); return null; }));
            timings.put("multiline_edit_ms", timeColors(editor, "multiline comment", target + 3, editedSpans, () -> {
                editor.writingArea.insert("/*\n", 0);
                reveal(editor, target + 3);
                return null;
            }));
            timings.put("undo_ms", timeColors(editor, "undo", target, originalSpans, () -> {
                editor.undoManager.undo();
                reveal(editor, target);
                return null;
            }));
            timings.put("edit_burst_ms", timeColors(editor, "neutral edit burst", target + 2, burstSpans, () -> {
                editor.writingArea.insert(" ", 0);
                editor.writingArea.insert(" ", 0);
                reveal(editor, target + 2);
                return null;
            }));
            edt(() -> {
                editor.writingArea.getDocument().remove(0, 2);
                if (!editor.getCurrentBuffer().getContent().equals(original)) throw new AssertionError("source not restored");
                return null;
            });
            if (args.length > 1) {
                Path sibling = Path.of(args[1]).toRealPath();
                edt(() -> { editor.openFileAsync(sibling.toFile()); return null; });
                waitFor(() -> editor.getCurrentBuffer().hasFilePath()
                    && sibling.equals(editor.getCurrentBuffer().getFile().toPath()), "second buffer install");
                FileBuffer other = edt(editor::getCurrentBuffer);
                var otherSpans = oracle(other, editor.configManager, other.getContent(), 0);
                timeColors(editor, "second buffer", 0, otherSpans, () -> { reveal(editor, 0); return null; });
                timings.put("switch_burst_ms", timeColors(editor, "rapid buffer switch", target, originalSpans, () -> {
                    editor.loadBufferIntoEditor(buffer);
                    editor.loadBufferIntoEditor(other);
                    editor.loadBufferIntoEditor(buffer);
                    reveal(editor, target);
                    return null;
                }));
            }
            System.out.println("CODE_VIEWPORT_PASS " + MiniJson.stringify(timings) + "\n" + editor.perfService.report());
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
        edt(() -> {
            editor.buffers.forEach(buffer -> buffer.setModified(false));
            editor.closeEditor();
            return null;
        });
        System.exit(0);
    }
}
