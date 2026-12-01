package shed;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/** Source editor qualification with a fixed in-process LSP peer on private Xvfb. */
public final class LanguageResponseQualification {
    private static <T> T edt(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(Callable<Boolean> condition, String detail) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!edt(condition)) {
            if (System.nanoTime() >= deadline) throw new AssertionError(detail);
            Thread.sleep(5);
        }
    }

    private static double millis(long started) {
        return (System.nanoTime() - started) / 1e6;
    }

    private static void publish(InProcessLspFixture peer, String uri, int version, boolean empty) {
        var position = Map.of("line", 0, "character", 0);
        var diagnostic = Map.of("message", "Controlled warning", "severity", 2,
            "range", Map.of("start", position, "end", Map.of("line", 0, "character", 4)));
        peer.send(Map.of("jsonrpc", "2.0", "method", "textDocument/publishDiagnostics",
            "params", Map.of("uri", uri, "version", version, "diagnostics", empty ? List.of() : List.of(diagnostic))));
    }

    private static void paintSource(Texteditor editor) {
        editor.writingArea.paintImmediately(editor.writingArea.getVisibleRect());
    }

    private static void paintCompletion(Texteditor editor) {
        editor.completionPopup.paintImmediately(editor.completionPopup.getVisibleRect());
    }

    public static void main(String[] arguments) throws Exception {
        Path document = Path.of(arguments[0]).toRealPath();
        Path sibling = Path.of(arguments[1]).toRealPath();
        boolean multiplexed = arguments.length < 3 || "candidate".equals(arguments[2]);
        Texteditor editor = edt(() -> new Texteditor(new String[]{document.toString()}));
        try (var peer = new InProcessLspFixture(); var worker = Executors.newSingleThreadExecutor()) {
            var metrics = new HashMap<String, Object>();
            await(() -> !editor.stagedStartupPending && editor.getCurrentBuffer().hasFilePath()
                && editor.getCurrentBuffer().getFile().toPath().equals(document), "initial buffer did not load");
            FileBuffer original = edt(editor::getCurrentBuffer);
            String originalText = edt(original::getContent);
            String uri = document.toUri().toString();
            edt(() -> { editor.openFileAsync(sibling.toFile()); return null; });
            await(() -> editor.getCurrentBuffer().hasFilePath() && editor.getCurrentBuffer().getFile().toPath().equals(sibling),
                "large indexed buffer did not open");
            FileBuffer indexed = edt(editor::getCurrentBuffer);
            var indexField = InputController.class.getDeclaredField("openBufferCompletionIndex");
            indexField.setAccessible(true);
            var index = (OpenBufferCompletionIndex) indexField.get(editor.inputController);
            await(() -> index.hasSnapshot(indexed, indexed.textSnapshot()), "the large local word index was not installed");
            edt(() -> { editor.loadBufferIntoEditor(original); return null; });
            LspClient client = peer.client();
            LspServerKey key = new LspServerKey("java", edt(() -> editor.lspController.resolveWorkspaceRoot(document.getParent())));
            edt(() -> {
                editor.lspClients.put(key, client);
                client.setDiagnosticsChangedHandler(() -> SwingUtilities.invokeLater(editor::scheduleDiagnosticRefresh));
                editor.syncLspOpen(original);
                editor.setMode(EditorMode.INSERT);
                editor.writingArea.setCaretPosition(originalText.indexOf("\nuniqu\n") + "\nuniqu".length());
                return null;
            });
            peer.await("textDocument/didOpen");
            int version = edt(() -> editor.lspDocumentVersions.get(uri));

            var held = worker.submit(() -> client.definition(uri, 0, 0));
            var definition = peer.await("textDocument/definition");
            try {
                long started = System.nanoTime();
                edt(() -> { editor.showInlineCompletion(); return null; });
                metrics.put("completion_submit_ms", millis(started));
                var completion = multiplexed ? peer.await("textDocument/completion") : null;
                if (completion != null) metrics.put("completion_wire_ms", millis(started));
                await(() -> editor.isCompletionPopupVisible() && "uniqueLocal".equals(editor.completionModel.getElementAt(0).getLabel())
                    && "open buffer".equals(editor.completionModel.getElementAt(0).getDetail()),
                    "local completion did not appear while definition was pending");
                edt(() -> { paintCompletion(editor); return null; });
                metrics.put("local_popup_ms", millis(started));
                if (held.isDone()) throw new AssertionError("definition was no longer pending at local popup");

                long received = System.nanoTime();
                publish(peer, uri, version, false);
                await(() -> !editor.diagnosticRanges.isEmpty(), "current diagnostics did not arrive while definition was pending");
                edt(() -> { paintSource(editor); return null; });
                metrics.put("diagnostic_publish_to_component_paint_ms", millis(received));

                boolean released = !multiplexed;
                if (released) {
                    peer.respond(definition, InProcessLspFixture.location("file:///definition.java"));
                    completion = peer.await("textDocument/completion");
                    metrics.put("completion_wire_ms", millis(started));
                }
                long response = System.nanoTime();
                peer.respond(completion, List.of(Map.of("label", "uniqueServer", "insertTextFormat", 2,
                    "insertText", "uniqueServer(${1:value})")));
                await(() -> editor.isCompletionPopupVisible() && "uniqueServer".equals(editor.completionModel.getElementAt(0).getLabel()),
                    "server completion did not replace local suggestions");
                edt(() -> { paintCompletion(editor); return null; });
                metrics.put("server_response_to_component_paint_ms", millis(response));
                if (multiplexed && held.isDone()) throw new AssertionError("completion did not overtake the pending definition");
                edt(() -> {
                    editor.completionPopupAccept();
                    int first = editor.writingArea.getSelectionStart(), last = editor.writingArea.getSelectionEnd();
                    if (!editor.writingArea.getText().contains("\nuniqueServer(value)\n")
                        || !"value".equals(editor.writingArea.getText(first, last - first))) {
                        throw new AssertionError("server completion or snippet placeholder was applied incorrectly");
                    }
                    editor.flushLspChange(original);
                    return null;
                });
                peer.await("textDocument/didChange");
            } finally {
                if (!held.isDone()) peer.respond(definition, InProcessLspFixture.location("file:///definition.java"));
                held.get(3, TimeUnit.SECONDS);
            }

            int currentVersion = edt(() -> editor.lspDocumentVersions.get(uri));
            if (currentVersion <= version) throw new AssertionError("document version did not advance");
            long nextReport = System.nanoTime();
            publish(peer, uri, version, false);
            publish(peer, uri, currentVersion, false);
            await(() -> !editor.diagnosticRanges.isEmpty(), "diagnostics missing on the edited version");
            edt(() -> { paintSource(editor); return null; });
            metrics.put("edited_diagnostic_publish_to_component_paint_ms", millis(nextReport));
            long clear = System.nanoTime();
            publish(peer, uri, currentVersion, true);
            publish(peer, uri, version, false);
            await(() -> editor.diagnosticRanges.isEmpty(), "empty diagnostics did not clear");
            metrics.put("diagnostics_clear_ms", millis(clear));
            await(() -> client.diagnosticReport(uri).version() == currentVersion
                && client.diagnosticReport(uri).entries().isEmpty(), "stale diagnostic replaced an empty report");

            publish(peer, uri, currentVersion, false);
            await(() -> !editor.diagnosticRanges.isEmpty(), "diagnostic was not reinstalled");
            edt(() -> { editor.openFileAsync(sibling.toFile()); return null; });
            await(() -> editor.getCurrentBuffer().hasFilePath() && editor.getCurrentBuffer().getFile().toPath().equals(sibling),
                "second buffer did not open");
            edt(() -> {
                if (!editor.diagnosticRanges.isEmpty()) throw new AssertionError("first buffer diagnostics followed the second");
                return null;
            });
            publish(peer, uri, currentVersion, false);
            edt(() -> { editor.loadBufferIntoEditor(original); return null; });
            await(() -> !editor.diagnosticRanges.isEmpty(), "matching diagnostics were not restored on return to buffer");
            metrics.put("perf", editor.perfService.report());
            System.out.println("LANGUAGE_RESPONSE_PASS " + MiniJson.stringify(metrics));
        } catch (Throwable failure) {
            failure.printStackTrace();
            edt(() -> {
                var labels = editor.completionModel == null ? List.of() : java.util.Collections.list(editor.completionModel.elements())
                    .stream().map(LspClient.CompletionItem::getLabel).toList();
                System.err.printf("completion prefix=%s visible=%s labels=%s%n", editor.currentCompletionPrefix(),
                    editor.isCompletionPopupVisible(), labels);
                System.err.println(editor.perfService.report());
                return null;
            });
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
