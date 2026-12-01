package shed;

import java.awt.Container;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.tree.TreePath;

/** Verifies startup milestones and delivers a real X11 key to the first intended buffer. */
public final class StartupReadinessQualification {
    private static <T> T edt(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(Callable<Boolean> ready, String operation) throws Exception {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (!edt(ready)) {
            if (System.nanoTime() >= deadline) throw new AssertionError(operation);
            Thread.sleep(5);
        }
    }

    private static double millis(long start) { return (System.nanoTime() - start) / 1e6; }

    private static JTree explorerTree(Container container) {
        for (var child : container.getComponents()) {
            if (child instanceof JTree tree) return tree;
            if (child instanceof Container nested) {
                JTree found = explorerTree(nested);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean explorerReady(Texteditor editor, int entries) {
        if (editor.fileExplorer == null || !editor.explorerSidebar.isOpen()) return false;
        JTree tree = explorerTree(editor.fileExplorer);
        if (tree == null || tree.getRowCount() < entries + 1) return false;
        tree.paintImmediately(tree.getVisibleRect());
        return true;
    }

    private static boolean correctKeyword(Texteditor editor) {
        var spans = editor.syntaxUiController.currentSyntaxSpans(editor.writingArea);
        if (spans.isEmpty() || spans.getFirst().start != 0 || spans.getFirst().end != 6
            || !editor.configManager.getSyntaxKeywordColor().equals(spans.getFirst().color)) return false;
        editor.writingArea.paintImmediately(editor.writingArea.getVisibleRect());
        return true;
    }

    public static void main(String[] args) throws Exception {
        int entries = Integer.parseInt(args[0]);
        Path source = "-".equals(args[1]) ? null : Path.of(args[1]).toRealPath();
        Path secondProject = "-".equals(args[2]) ? null : Path.of(args[2]).toRealPath();
        String[] launch = Arrays.copyOfRange(args, 3, args.length);
        var metrics = new LinkedHashMap<String, Object>();
        try {
            Robot keyboard = new Robot();
            keyboard.setAutoDelay(0);
            long started = System.nanoTime();
            var syntaxReady = new CompletableFuture<Double>();
            var treeReady = new CompletableFuture<Double>();
            var gitReady = new CompletableFuture<Double>();
            if (source == null) syntaxReady.complete(null);
            if (entries == 0) {
                treeReady.complete(null);
                gitReady.complete(null);
            }
            var editor = edt(() -> {
                var value = new Texteditor(launch);
                var timer = new Timer(5, event -> {
                    if (!syntaxReady.isDone() && value.getCurrentBuffer().hasFilePath()
                        && source.equals(value.getCurrentBuffer().getFile().toPath()) && correctKeyword(value))
                        syntaxReady.complete(millis(started));
                    if (!treeReady.isDone() && explorerReady(value, entries)) treeReady.complete(millis(started));
                    if (!gitReady.isDone() && "audit".equals(value.gitBranch)) gitReady.complete(millis(started));
                    if (syntaxReady.isDone() && treeReady.isDone() && gitReady.isDone()) ((Timer) event.getSource()).stop();
                });
                timer.start();
                return value;
            });
            metrics.put("constructor_return_ms", millis(started));

            await(() -> {
                FileBuffer buffer = editor.getCurrentBuffer();
                if (buffer == null || !editor.writingArea.isEditable()) return false;
                return source == null ? !buffer.hasFilePath() : buffer.hasFilePath() && source.equals(buffer.getFile().toPath());
            }, "intended editable startup buffer did not install");
            metrics.put("editable_buffer_ms", millis(started));
            FileBuffer target = edt(editor::getCurrentBuffer);
            String original = edt(target::getContent);
            int insertion = source == null ? 0 : original.indexOf('\n');
            edt(() -> { editor.requestActivePaneFocus(); editor.writingArea.setCaretPosition(insertion); return null; });
            await(() -> editor.writingArea.isFocusOwner(), "source never acquired keyboard focus");
            long keySent = System.nanoTime();
            keyboard.keyPress(KeyEvent.VK_X);
            keyboard.keyRelease(KeyEvent.VK_X);
            await(() -> editor.getCurrentBuffer() == target && "x".equals(editor.writingArea.getText(insertion, 1)), "first key missed its buffer");
            edt(() -> { editor.writingArea.paintImmediately(editor.writingArea.getVisibleRect()); return null; });
            metrics.put("first_key_paint_ms", millis(started));
            metrics.put("key_to_paint_ms", millis(keySent));
            edt(() -> {
                editor.undoManager.undo();
                if (!target.getContent().equals(original)) throw new AssertionError("first edit did not undo exactly");
                return null;
            });

            if (source != null) metrics.put("correct_syntax_paint_ms", syntaxReady.get(15, TimeUnit.SECONDS));
            if (entries > 0) {
                metrics.put("explorer_paint_ms", treeReady.get(15, TimeUnit.SECONDS));
                metrics.put("git_branch_ready_ms", gitReady.get(15, TimeUnit.SECONDS));
                var tree = edt(() -> explorerTree(editor.fileExplorer));
                var nested = edt(() -> (FileTreeModel.Node) tree.getModel().getChild(tree.getModel().getRoot(), 0));
                if (!"nested".equals(nested.file().getName())) throw new AssertionError("directories are not sorted first");
                long expand = System.nanoTime();
                edt(() -> { tree.expandPath(new TreePath(nested.getPath())); return null; });
                await(() -> nested.getChildCount() == 1 && tree.isExpanded(new TreePath(nested.getPath())),
                    "expansion did not preserve the nested entry");
                metrics.put("expand_ms", millis(expand));
            }

            if (secondProject != null) {
                edt(() -> { editor.workspaceController.addDirectory(secondProject.toFile(), true); return null; });
                await(() -> explorerReady(editor, 1) && "other".equals(editor.gitBranch)
                    && secondProject.toFile().equals(editor.fileExplorer.agentFileAtRow(0))
                    && "Replacement.txt".equals(editor.fileExplorer.agentFileAtRow(1).getName()),
                    "a previous project survived a workspace switch");
            }

            metrics.put("perf", edt(editor.perfService::report));
            System.out.println("STARTUP_READINESS " + MiniJson.stringify(metrics));
            edt(() -> { target.setModified(false); editor.closeEditor(); return null; });
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
