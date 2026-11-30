package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class LspTransportConcurrencyTest {
    @Test void pullDiagnosticsReuseTheResultIdButRejectALateResponseForAnOlderVersion() throws Exception {
        try (var peer = new InProcessLspFixture(true);
             var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var client = peer.client();
            String uri = "file:///source.java";
            try {
                client.didOpen(uri, "java", "abc", 1);
                var first = worker.submit(() -> client.pullDiagnostics(uri));
                var request = peer.await("textDocument/diagnostic");
                peer.respond(request, java.util.Map.of("kind", "full", "resultId", "same",
                    "items", java.util.List.of(java.util.Map.of("message", "warning"))));
                var items = first.get(2, TimeUnit.SECONDS);
                assertEquals(1, items.size());

                var delayed = worker.submit(() -> client.pullDiagnostics(uri));
                request = peer.await("textDocument/diagnostic");
                client.didChange(uri, 2, "abcd");
                peer.respond(request, java.util.Map.of("kind", "unchanged", "resultId", "same"));
                assertTrue(delayed.get(2, TimeUnit.SECONDS).isEmpty());
                assertNull(client.diagnosticReport(uri));

                var current = worker.submit(() -> client.pullDiagnostics(uri));
                request = peer.await("textDocument/diagnostic");
                assertEquals("same", MiniJson.asObject(request.get("params")).get("previousResultId"));
                peer.respond(request, java.util.Map.of("kind", "unchanged", "resultId", "same"));
                assertEquals(items, current.get(2, TimeUnit.SECONDS));
                assertEquals(2, client.diagnosticReport(uri).version());
            } finally {
                client.stop();
            }
        }
    }

    @Test void diagnosticsAreVersionedAndDeliveredWhileAnotherRequestWaits() throws Exception {
        try (var peer = new InProcessLspFixture();
             var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            LspClient client = peer.client();
            String uri = "file:///source.java", other = "file:///other.java";
            var notifications = new java.util.concurrent.LinkedBlockingQueue<LspClient.DiagnosticReport>();
            client.didOpen(uri, "java", "abc", 10);
            client.didOpen(other, "java", "abc", 11);
            client.setDiagnosticsChangedHandler(() -> {
                var report = client.diagnosticReport(other);
                if (report != null) notifications.offer(report);
            });
            var held = worker.submit(() -> client.definition(uri, 0, 0));
            var definition = peer.await("textDocument/definition");
            try {
                var warning = java.util.Map.of("message", "warning", "severity", 2);
                publish(peer, uri, 10, java.util.List.of(warning));
                publish(peer, other, 11, java.util.List.of());
                assertNotNull(notifications.poll(1, TimeUnit.SECONDS));
                assertFalse(held.isDone());
                assertEquals(10, client.diagnosticReport(uri).version());

                client.didChange(uri, 12, "abcd");
                assertNull(client.diagnosticReport(uri));
                publish(peer, uri, 12, java.util.List.of());
                publish(peer, uri, 10, java.util.List.of(warning));
                publish(peer, other, 11, java.util.List.of());
                awaitReaderBarrier(peer, client, notifications, uri, 12);
                assertTrue(client.diagnosticReport(uri).entries().isEmpty());

                client.didClose(uri);
                client.didOpen(uri, "java", "fresh", 13);
                publish(peer, uri, 12, java.util.List.of(warning));
                publish(peer, uri, null, java.util.List.of(warning));
                publish(peer, other, 11, java.util.List.of());
                awaitReaderBarrier(peer, client, notifications, uri, 13);
                assertEquals(1, client.diagnosticReport(uri).entries().size());
            } finally {
                peer.respond(definition, InProcessLspFixture.location("file:///target.java"));
                held.get(2, TimeUnit.SECONDS);
                client.stop();
            }
        }
    }

    private static void publish(InProcessLspFixture peer, String uri, Integer version, java.util.List<?> items) {
        var params = new java.util.HashMap<String, Object>();
        params.put("uri", uri);
        params.put("diagnostics", items);
        if (version != null) params.put("version", version);
        peer.send(java.util.Map.of("jsonrpc", "2.0", "method", "textDocument/publishDiagnostics", "params", params));
    }

    private static void awaitReaderBarrier(InProcessLspFixture peer, LspClient client,
            java.util.concurrent.BlockingQueue<LspClient.DiagnosticReport> notifications,
            String uri, int version) throws Exception {
        // A unique next binding acts as a FIFO reader sentinel.
        String barrier = "file:///barrier.java";
        client.didOpen(barrier, "java", "", version);
        publish(peer, barrier, version, java.util.List.of());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (client.diagnosticReport(barrier) == null && System.nanoTime() < deadline) {
            notifications.poll(10, TimeUnit.MILLISECONDS);
        }
        assertNotNull(client.diagnosticReport(barrier));
        assertNotNull(client.diagnosticReport(uri));
        assertEquals(version, client.diagnosticReport(uri).version());
    }

    @Test void cancellationDoesNotWaitForAnotherFeaturesResponse() throws Exception {
        try (var peer = new InProcessLspFixture()) {
            LspClient client = peer.client();
            Thread first = new Thread(() -> client.hover("file:///source.java", 0, 0), "b1a-first-request");
            CountDownLatch entered = new CountDownLatch(1), cancelled = new CountDownLatch(1);
            Thread second = new Thread(() -> {
                entered.countDown();
                client.definition("file:///source.java", 0, 0);
                cancelled.countDown();
            }, "b1a-cancelled-request");
            first.start();
            var firstRequest = peer.await("textDocument/hover");
            try {
                second.start(); assertTrue(entered.await(2, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (second.getState() == Thread.State.RUNNABLE && System.nanoTime() < deadline) Thread.onSpinWait();
                second.interrupt();
                assertTrue(cancelled.await(1, TimeUnit.SECONDS), "cancelled definition still waits for unrelated transport owner");
                assertTrue(first.isAlive(), "the held peer response must still be outstanding");
                assertTrue(peer.requests.stream().noneMatch(request -> "textDocument/definition".equals(request.get("method"))));
            } finally {
                peer.respond(firstRequest, java.util.Map.of("contents", "hover"));
                first.join(3000); second.interrupt(); second.join(3000); client.stop();
                assertFalse(first.isAlive()); assertFalse(second.isAlive());
            }
        }
    }
    @Test void notificationPollingAndDocumentChangesDoNotWaitForDefinition() throws Exception {
        try (var peer = new InProcessLspFixture()) {
            LspClient client = peer.client();
            var result = new java.util.concurrent.atomic.AtomicReference<LspClient.Location>();
            Thread requestThread = new Thread(() -> result.set(client.definition("file:///source.java", 0, 0)), "b1a-held-definition");
            requestThread.start(); var definition = peer.await("textDocument/definition");
            CountDownLatch input = new CountDownLatch(1);
            javax.swing.SwingUtilities.invokeLater(() -> {
                client.drainNotifications();
                client.didChange("file:///source.java", 2, java.util.List.of(new LspDocumentChange(0, 0, 0, 0, "human")), null);
                input.countDown();
            });
            try {
                assertTrue(input.await(2, TimeUnit.SECONDS), "UI polling or notification write waited for the response");
                var change = MiniJson.asObject(peer.await("textDocument/didChange").get("params"));
                assertEquals(2, MiniJson.asInt(MiniJson.asObject(change.get("textDocument")).get("version")));
                peer.respond(definition, InProcessLspFixture.location("file:///target.java")); requestThread.join(2000);
                assertNotNull(result.get());
            } finally {
                peer.respond(definition, InProcessLspFixture.location("file:///target.java"));
                requestThread.interrupt(); requestThread.join(3000); client.stop();
                assertFalse(requestThread.isAlive());
            }
        }
    }

    @Test void definitionCompletionAndReferencesKeepTheirOwnResponses() throws Exception {
        try (var peer = new InProcessLspFixture()) {
            LspClient client = peer.client();
            var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var definition = workers.submit(() -> client.definition("file:///source.java", 0, 2));
                var defRequest = peer.await("textDocument/definition");
                var completion = workers.submit(() -> client.completion("file:///source.java", 0, 2));
                // Both features may wait, but their transport serialization must not hold the EDT.
                CountDownLatch input = new CountDownLatch(1);
                javax.swing.SwingUtilities.invokeLater(input::countDown);
                assertTrue(input.await(2, TimeUnit.SECONDS));
                peer.respond(defRequest, InProcessLspFixture.location("file:///definition.java"));
                var compRequest = peer.await("textDocument/completion");
                peer.respond(compRequest, java.util.List.of(java.util.Map.of("label", "completion-value")));
                assertEquals("file:///definition.java", definition.get(2, TimeUnit.SECONDS).getUri());
                assertEquals("completion-value", completion.get(2, TimeUnit.SECONDS).getFirst().getLabel());
                var references = workers.submit(() -> client.references("file:///source.java", 0, 2, true));
                var refsRequest = peer.await("textDocument/references");
                peer.respond(refsRequest, InProcessLspFixture.location("file:///references.java"));
                assertEquals("file:///references.java", references.get(2, TimeUnit.SECONDS).getFirst().getUri());
            } finally { workers.shutdownNow(); assertTrue(workers.awaitTermination(3, TimeUnit.SECONDS)); client.stop(); }
        }
    }

}
