package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LspLocationRequestsTest {
    @TempDir Path directory;

    static <T> T edt(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> { try { result.set(action.call()); } catch (Throwable error) { failure.set(error); } });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return result.get();
    }

    static Map<String, Object> location(Path file, int line, int character) {
        return Map.of("uri", file.toUri().toString(), "range", Map.of("start", Map.of("line", line, "character", character),
            "end", Map.of("line", line, "character", character + 1)));
    }

    final class Harness implements AutoCloseable {
        final InProcessLspFixture peer = new InProcessLspFixture();
        final LspClient client;
        final AsyncJobService jobs = new AsyncJobService(20);
        final FileBuffer buffer;
        final EditorPane pane;
        final Path source = directory.resolve("Source.java");
        final List<LspLocationRequests.Result> results = new ArrayList<>();
        final List<String> messages = new ArrayList<>();
        final LspLocationRequests requests;
        final CountDownLatch completed = new CountDownLatch(1);
        Integer version = 1;
        boolean valid = true;

        Harness() throws Exception {
            client = peer.client();
            buffer = edt(() -> {
                var b = FileBuffer.createScratch("Source.java", "class Source {\n\tint value;\r\n\tint read() { return value; }\n}\n");
                b.retargetFile(source.toFile());
                return b;
            });
            pane = edt(() -> { var p = LspDefinitionRequestsTest.pane(buffer); p.setBuffer(buffer); p.getTextArea().setCaretPosition(20); return p; });
            requests = edt(() -> new LspLocationRequests(jobs, result -> {
                assertTrue(SwingUtilities.isEventDispatchThread()); results.add(result); completed.countDown();
            }, message -> {
                assertTrue(SwingUtilities.isEventDispatchThread()); messages.add(message); completed.countDown();
            }));
        }

        String request(LspLocationRequests.Kind kind) throws Exception {
            return edt(() -> {
                String uri = source.toUri().toString();
                var context = LspDefinitionRequests.Context.capture(buffer, pane, client, uri, version);
                Map<String, VersionedTextSnapshot> open = Map.of(source.toFile().getAbsolutePath(), buffer.textSnapshot());
                return requests.request(kind, context, "value", open,
                    () -> valid && context.current(buffer, pane, client, uri, version, false));
            });
        }

        void idle() throws Exception {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (System.nanoTime() < end) {
                if (!edt(requests::pending) && jobs.list().stream().noneMatch(job -> job.getStatus() == AsyncJobService.Status.RUNNING)) return;
                TimeUnit.MILLISECONDS.sleep(1);
            }
            fail("location work did not retire");
        }

        @Override public void close() throws Exception {
            edt(() -> { requests.close(); return null; });
            jobs.shutdownNow(); if (client.isAlive()) client.stop(); peer.close();
        }
    }

    @Test void referencesArriveOnEdtWithOpenAndDiskPreviewsWithoutEditingSource() throws Exception {
        Path other = directory.resolve("Other.java");
        Files.writeString(other, "class Other {\n  int use(Source s) {\n    return s.value;\n  }\n}\n");
        try (Harness h = new Harness()) {
            String before = edt(h.buffer::getContent);
            assertEquals("Finding references…", h.request(LspLocationRequests.Kind.REFERENCES));
            var request = h.peer.await("textDocument/references");
            var params = MiniJson.asObject(request.get("params"));
            assertEquals(1, MiniJson.asInt(MiniJson.asObject(params.get("position")).get("line")));
            assertEquals(Boolean.TRUE, MiniJson.asObject(params.get("context")).get("includeDeclaration"));
            edt(() -> { assertTrue(h.results.isEmpty()); assertTrue(h.requests.pending()); return null; });
            h.peer.respond(request, List.of(location(h.source, 1, 5), location(other, 2, 13), location(directory.resolve("Missing.java"), 0, 0)));
            assertTrue(h.completed.await(2, TimeUnit.SECONDS)); h.idle();
            edt(() -> {
                var result = h.results.getFirst();
                assertEquals(3, result.locations().size());
                assertEquals("value", result.symbol());
                assertEquals("int value;", result.previews().get(0).line());
                assertTrue(result.previews().get(0).context().contains("› 2      int value;"), result.previews().get(0).context());
                assertEquals("return s.value;", result.previews().get(1).line());
                assertEquals(LspLocationRequests.Preview.NONE, result.previews().get(2));
                assertEquals(before, h.buffer.getContent()); assertFalse(h.buffer.isModified());
                assertEquals(20, h.pane.getTextArea().getCaretPosition()); return null;
            });
        }
    }

    @Test void emptyAndErrorResponsesReportNoLocationsLikeDefinition() throws Exception {
        for (boolean error : new boolean[]{false, true}) try (Harness h = new Harness()) {
            h.request(LspLocationRequests.Kind.REFERENCES);
            var request = h.peer.await("textDocument/references");
            if (error) h.peer.error(request); else h.peer.respond(request, List.of());
            assertTrue(h.completed.await(2, TimeUnit.SECONDS)); h.idle();
            edt(() -> { assertTrue(h.results.getFirst().locations().isEmpty()); assertTrue(h.messages.isEmpty()); return null; });
        }
    }

    @Test void unsupportedImplementationSendsNoRequestAndReportsNoResults() throws Exception {
        try (Harness h = new Harness()) {
            assertEquals("Finding implementations…", h.request(LspLocationRequests.Kind.IMPLEMENTATIONS));
            assertTrue(h.completed.await(2, TimeUnit.SECONDS)); h.idle();
            assertTrue(h.peer.requests.stream().noneMatch(message -> "textDocument/implementation".equals(message.get("method"))));
            edt(() -> { assertEquals(LspLocationRequests.Kind.IMPLEMENTATIONS, h.results.getFirst().kind());
                assertTrue(h.results.getFirst().locations().isEmpty()); return null; });
        }
    }

    @Test void editingTheSourceWhilePendingCancelsAndDiscardsTheResponse() throws Exception {
        try (Harness h = new Harness()) {
            h.request(LspLocationRequests.Kind.REFERENCES);
            var request = h.peer.await("textDocument/references");
            edt(() -> { h.buffer.getDocument().insertString(0, "// ", null); h.requests.sourceChanged(h.buffer); return null; });
            assertEquals(request.get("id"), MiniJson.asObject(h.peer.await("$/cancelRequest").get("params")).get("id"));
            h.peer.respond(request, List.of(location(h.source, 1, 5))); h.idle();
            edt(() -> { assertTrue(h.results.isEmpty()); assertTrue(h.messages.isEmpty()); return null; });
        }
    }

    @Test void staleContextAndReplacementRequestsDeliverOnlyTheLatestCurrentResult() throws Exception {
        try (Harness h = new Harness()) {
            h.request(LspLocationRequests.Kind.REFERENCES);
            var first = h.peer.await("textDocument/references");
            edt(() -> { h.pane.getTextArea().setCaretPosition(3); return null; });
            h.peer.respond(first, List.of(location(h.source, 1, 5))); h.idle();
            edt(() -> { assertTrue(h.results.isEmpty()); return null; });
            h.request(LspLocationRequests.Kind.REFERENCES);
            var replaced = h.peer.await("textDocument/references");
            h.request(LspLocationRequests.Kind.REFERENCES);
            h.peer.respond(replaced, List.of(location(h.source, 0, 0)));
            var latest = h.peer.await("textDocument/references");
            h.peer.respond(latest, List.of(location(h.source, 2, 1)));
            assertTrue(h.completed.await(2, TimeUnit.SECONDS)); h.idle();
            edt(() -> { assertEquals(1, h.results.size()); assertEquals(2, h.results.getFirst().locations().getFirst().getLine()); return null; });
        }
    }

    @Test void previewsHandleLineEndingsTabsBoundsAndLongLines() {
        var text = VersionedTextSnapshot.of("one\r\n\ttwo\r\nthree\n" + "x".repeat(400));
        var preview = LspLocationRequests.preview(text, 1, 1);
        assertEquals("two", preview.line());
        assertEquals("  1  one\n› 2      two\n  3  three", preview.context());
        assertEquals(LspLocationRequests.Preview.NONE, LspLocationRequests.preview(text, 9, 1));
        assertEquals(LspLocationRequests.Preview.NONE, LspLocationRequests.preview(text, -1, 1));
        String longLine = LspLocationRequests.preview(text, 3, 0).line();
        assertEquals(LspLocationRequests.MAX_LINE_PREVIEW, longLine.length()); assertTrue(longLine.endsWith("…"));
        assertNull(LspLocationRequests.localPath("jdt://contents/java.base/String.class"));
        assertEquals(List.of(LspLocationRequests.Preview.NONE),
            LspLocationRequests.previews(List.of(new LspClient.Location("jdt://x", 0, 0)), Map.of(), () -> false));
    }

    @Test void pickerRowsUseWorkspacePathsAndCountFiles() {
        Path root = directory.resolve("project");
        String inside = root.resolve("src/A.java").toString();
        String outside = directory.resolve("lib/B.java").toString();
        assertEquals(Path.of("src", "A.java").toString(), LspLocationPicker.displayPath(inside, root));
        assertEquals(outside, LspLocationPicker.displayPath(outside, root));
        assertEquals(outside, LspLocationPicker.displayPath(outside, null));
        var preview = new LspLocationRequests.Preview("call()", "› 3  call()");
        var rows = new ArrayList<>(List.of(
            new LspLocationPicker.Row(new LspClient.Location("file:///b", 9, 0), outside, outside, preview),
            new LspLocationPicker.Row(new LspClient.Location("file:///a", 4, 7), inside, "src/A.java", preview),
            new LspLocationPicker.Row(new LspClient.Location("file:///a", 2, 1), inside, "src/A.java", preview)));
        rows.sort(LspLocationPicker.ORDER);
        // lib/B.java sorts before project/src/A.java; lines sort numerically within a file.
        assertEquals(List.of(10, 3, 5), rows.stream().map(LspLocationPicker.Row::line).toList());
        assertArrayEquals(new String[] {"src/A.java", "3", "2", "call()"}, LspLocationPicker.tableRows(rows).get(1));
        assertEquals("3 references to read in 2 files", LspLocationPicker.summary(LspLocationRequests.Kind.REFERENCES, "read", rows));
        assertEquals("1 implementation in 1 file", LspLocationPicker.summary(LspLocationRequests.Kind.IMPLEMENTATIONS, "", rows.subList(0, 1)));
    }
}
