package shed;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/** Measures Swing dispatch while an in-process language server stalls a document write. */
public final class LspWriteQualification {
    public static void main(String[] args) throws Exception {
        boolean asynchronous = "candidate".equals(args[0]);
        try (var peer = new InProcessLspFixture()) {
            var client = peer.client();
            peer.await("initialized");
            var pause = peer.pauseDocumentOpen();
            try {
                SwingUtilities.invokeLater(() -> client.didOpen("file:///synthetic-project/A.java", "java", "class A {}\n"));
                if (!pause.reached().await(3, TimeUnit.SECONDS)) throw new AssertionError("write not attempted");
                long started = System.nanoTime();
                var dispatch = new CompletableFuture<Double>();
                SwingUtilities.invokeLater(() -> dispatch.complete((System.nanoTime() - started) / 1e6));
                Thread.sleep(150);
                boolean dispatchedDuringStall = dispatch.isDone();
                pause.release().countDown();
                peer.await("textDocument/didOpen");
                double delay = dispatch.get(3, TimeUnit.SECONDS);
                if (asynchronous != dispatchedDuringStall) throw new AssertionError("unexpected EDT stall");
                System.out.println("LSP_WRITE " + MiniJson.stringify(Map.of("queued_event_ms", delay,
                    "dispatched_during_stall", dispatchedDuringStall)));
            } finally {
                pause.release().countDown();
                client.stop();
            }
        }
        System.exit(0);
    }
}
