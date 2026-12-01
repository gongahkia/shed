package shed;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

public final class DiagnosticPaintQualification {
    private static <T> T edt(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(Callable<Boolean> condition, String operation) throws Exception {
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (!edt(condition)) {
            if (System.nanoTime() > deadline) throw new AssertionError(operation);
            Thread.sleep(8);
        }
    }

    private static Map<String, Object> diagnostic(int line) {
        return Map.of("message", "Controlled warning", "severity", 2, "range",
            Map.of("start", Map.of("line", line, "character", 0), "end", Map.of("line", line, "character", 5)));
    }

    private static boolean overlayVisible(Texteditor editor) {
        var area = editor.writingArea;
        Rectangle visible = area.getVisibleRect();
        var image = new BufferedImage(visible.width, visible.height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.translate(-visible.x, -visible.y);
            graphics.setClip(visible);
            editor.editorUiController.paintDiagnosticOverlay(graphics, area);
        } finally {
            graphics.dispose();
        }
        for (int y = 0; y < visible.height; y++) {
            for (int x = 0; x < visible.width; x++) if (image.getRGB(x, y) != 0) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]).toRealPath();
        var editor = edt(() -> new Texteditor(new String[]{source.toString()}));
        try (var peer = new InProcessLspFixture()) {
            await(() -> editor.getCurrentBuffer().hasFilePath() &&
                source.equals(editor.getCurrentBuffer().getFile().toPath()), "source not installed");
            var client = peer.client();
            var key = new LspServerKey("java", edt(() -> editor.lspController.resolveWorkspaceRoot(source.getParent())));
            var buffer = edt(editor::getCurrentBuffer);
            String uri = source.toUri().toString();
            edt(() -> {
                editor.lspClients.put(key, client);
                client.setDiagnosticsChangedHandler(() -> SwingUtilities.invokeLater(editor::scheduleDiagnosticRefresh));
                editor.syncLspOpen(buffer);
                return null;
            });
            peer.await("textDocument/didOpen");
            int version = edt(() -> editor.lspDocumentVersions.get(uri));
            for (int count : new int[]{0, 100, 3000, 3000, 100, 0}) {
                var diagnostics = new ArrayList<Map<String, Object>>();
                if (count > 0) diagnostics.add(diagnostic(0));
                for (int i = 1; i < count; i++) diagnostics.add(diagnostic(100 + i));
                peer.send(Map.of("jsonrpc", "2.0", "method", "textDocument/publishDiagnostics",
                    "params", Map.of("uri", uri, "version", version, "diagnostics", diagnostics)));
                await(() -> editor.diagnosticRanges.size() == count, "warning ranges not installed");
                var samples = edt(() -> {
                    var values = new ArrayList<Double>();
                    var rect = editor.writingArea.getVisibleRect();
                    if (rect.height <= 0 || !editor.writingArea.isShowing()) throw new AssertionError("empty surface");
                    for (int index = -8; index < 30; index++) {
                        long started = System.nanoTime();
                        editor.writingArea.paintImmediately(rect);
                        if (index >= 0) values.add((System.nanoTime() - started) / 1e6);
                    }
                    return values;
                });
                System.out.println("DIAGNOSTIC_PAINT " + MiniJson.stringify(Map.of("ranges", count, "paint_ms", samples)));
            }
            var many = new ArrayList<Map<String, Object>>();
            for (int i = 100; i < 3100; i++) many.add(diagnostic(i));
            peer.send(Map.of("jsonrpc", "2.0", "method", "textDocument/publishDiagnostics",
                "params", Map.of("uri", uri, "version", version, "diagnostics", many)));
            await(() -> editor.diagnosticRanges.size() == 3000, "the final warning set was not installed");
            edt(() -> {
                if (editor.problemsController.snapshot().size() != 3000) throw new AssertionError("Problems omitted an offscreen warning");
                if (overlayVisible(editor)) throw new AssertionError("warning appeared above its source line");
                int offset = editor.writingArea.getLineStartOffset(500);
                editor.writingArea.setCaretPosition(offset);
                var location = editor.writingArea.modelToView2D(offset).getBounds();
                editor.writingArea.scrollRectToVisible(location);
                if (!overlayVisible(editor)) throw new AssertionError("warning failed to reappear on scroll");
                return null;
            });
            edt(() -> { editor.closeEditor(); return null; });
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
