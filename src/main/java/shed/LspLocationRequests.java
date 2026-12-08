package shed;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * EDT-owned Find References and Go to Implementation requests. Transport waits and
 * source previews run on the job service; results reach the EDT only while the
 * originating buffer, pane, caret, client, and document version are unchanged.
 */
final class LspLocationRequests implements AutoCloseable {
    static final int CONTEXT_LINES = 2;
    static final int MAX_PREVIEW_FILES = 256;
    static final long MAX_PREVIEW_FILE_BYTES = 4L * 1024 * 1024;
    static final int MAX_LINE_PREVIEW = 240;

    enum Kind {
        REFERENCES("references", "reference", "References"),
        IMPLEMENTATIONS("implementations", "implementation", "Implementations");

        final String plural;
        final String singular;
        final String title;

        Kind(String plural, String singular, String title) {
            this.plural = plural;
            this.singular = singular;
            this.title = title;
        }

        List<LspClient.Location> fetch(LspClient client, String uri, int line, int character) {
            return this == REFERENCES ? client.references(uri, line, character, true) : client.implementations(uri, line, character);
        }

        String loading() { return "Finding " + plural + "…"; }
        String failure() { return "LSP " + (this == REFERENCES ? "references" : "implementation") + " failed: "; }
        String empty() { return "No " + plural + " found"; }
    }

    /** One source line and a few surrounding lines, numbered for the picker's detail pane. */
    record Preview(String line, String context) {
        static final Preview NONE = new Preview("", "");
    }

    record Result(Kind kind, LspDefinitionRequests.Context context, String symbol,
                  List<LspClient.Location> locations, List<Preview> previews) { }

    private record Request(Kind kind, LspDefinitionRequests.Context context, String symbol,
                           Map<String, VersionedTextSnapshot> openSources, BooleanSupplier current) { }
    private record Fetched(List<LspClient.Location> locations, List<Preview> previews) { }

    private AsyncJobService jobs;
    private Consumer<Result> results;
    private Consumer<String> message;
    private Request active;
    private Request pending;
    private int jobId = -1;
    private long generation;
    private boolean closed;

    LspLocationRequests(AsyncJobService jobs, Consumer<Result> results, Consumer<String> message) {
        this.jobs = Objects.requireNonNull(jobs);
        this.results = Objects.requireNonNull(results);
        this.message = Objects.requireNonNull(message);
    }

    /**
     * @param openSources immutable snapshots of open buffers keyed by absolute path, so previews
     *                    show unsaved text without touching Swing documents from the worker
     */
    String request(Kind kind, LspDefinitionRequests.Context context, String symbol,
                   Map<String, VersionedTextSnapshot> openSources, BooleanSupplier current) {
        requireEdt();
        if (closed) return "LSP unavailable";
        generation++;
        active = null;
        pending = new Request(kind, context, symbol == null ? "" : symbol, Map.copyOf(openSources), current);
        // Keep at most one job and one latest replacement, matching definition requests.
        if (jobId >= 0) jobs.cancel(jobId);
        else launch();
        return kind.loading();
    }

    private void launch() {
        Request request = pending;
        pending = null;
        if (request == null || !request.current().getAsBoolean()) return;
        active = request;
        long ticket = generation;
        Kind kind = request.kind();
        LspClient client = request.context().client();
        String uri = request.context().uri();
        int line = request.context().line(), character = request.context().character();
        Map<String, VersionedTextSnapshot> sources = request.openSources();
        jobId = jobs.submit("LSP " + kind.plural, token -> {
            if (token.isCancelled()) return null;
            List<LspClient.Location> locations = kind.fetch(client, uri, line, character);
            if (token.isCancelled() || locations == null) return null;
            return new Fetched(locations, previews(locations, sources, token::isCancelled));
        }, (job, fetched, error) -> complete(ticket, job, fetched, error));
    }

    private void complete(long ticket, AsyncJobService.JobSnapshot job, Fetched fetched, Exception error) {
        requireEdt();
        jobId = -1;
        Request request = active;
        active = null;
        if (closed) return;
        if (ticket == generation && request != null && request.current().getAsBoolean()
            && job.getStatus() != AsyncJobService.Status.CANCELLED) {
            if (error != null) message.accept(request.kind().failure() + error.getMessage());
            else if (fetched == null || fetched.locations().isEmpty()) {
                results.accept(new Result(request.kind(), request.context(), request.symbol(), List.of(), List.of()));
            } else {
                results.accept(new Result(request.kind(), request.context(), request.symbol(),
                    List.copyOf(fetched.locations()), List.copyOf(fetched.previews())));
            }
        }
        if (jobId < 0 && pending != null) launch();
    }

    void sourceChanged(FileBuffer buffer) {
        requireEdt();
        if ((active != null && active.context().buffer() == buffer) || (pending != null && pending.context().buffer() == buffer)) cancel();
    }

    boolean pending() {
        requireEdt();
        return jobId >= 0 || pending != null;
    }

    void cancel() {
        requireEdt();
        if (jobId < 0 && active == null && pending == null) return;
        generation++;
        active = pending = null;
        if (jobId >= 0 && jobs != null) jobs.cancel(jobId);
    }

    @Override public void close() {
        requireEdt();
        if (closed) return;
        cancel();
        closed = true;
        results = null;
        message = null;
        jobs = null;
    }

    /** Reads each referenced file at most once; unreadable, remote, or oversized sources have no preview. */
    static List<Preview> previews(List<LspClient.Location> locations, Map<String, VersionedTextSnapshot> openSources,
                                  BooleanSupplier cancelled) {
        Map<String, VersionedTextSnapshot> sources = new HashMap<>();
        List<Preview> previews = new ArrayList<>(locations.size());
        for (LspClient.Location location : locations) {
            if (cancelled.getAsBoolean()) return List.of();
            String path = localPath(location.getUri());
            VersionedTextSnapshot source = null;
            if (path != null) {
                source = sources.get(path);
                if (source == null && !sources.containsKey(path)) {
                    source = openSources.get(path);
                    if (source == null && sources.size() < MAX_PREVIEW_FILES) source = read(Path.of(path));
                    sources.put(path, source);
                }
            }
            previews.add(source == null ? Preview.NONE : preview(source, location.getLine(), CONTEXT_LINES));
        }
        return previews;
    }

    static Preview preview(VersionedTextSnapshot source, int line, int contextLines) {
        if (source == null || line < 0 || line >= source.lineCount()) return Preview.NONE;
        String text = trimLine(source.line(line)).strip();
        int first = Math.max(0, line - contextLines);
        int last = Math.min(source.lineCount() - 1, line + contextLines);
        int width = Integer.toString(last + 1).length();
        StringBuilder context = new StringBuilder();
        for (int index = first; index <= last; index++) {
            if (!context.isEmpty()) context.append('\n');
            String number = Integer.toString(index + 1);
            context.append(index == line ? "› " : "  ").append(" ".repeat(width - number.length())).append(number)
                .append("  ").append(trimLine(source.line(index)).replace("\t", "    "));
        }
        return new Preview(cap(text, MAX_LINE_PREVIEW), context.toString());
    }

    static String localPath(String uri) {
        if (uri == null || !uri.startsWith("file:")) return null;
        try {
            return Path.of(new URI(uri)).toFile().getAbsolutePath();
        } catch (IllegalArgumentException | java.net.URISyntaxException | java.nio.file.FileSystemNotFoundException error) {
            return null;
        }
    }

    private static VersionedTextSnapshot read(Path path) {
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_PREVIEW_FILE_BYTES) return null;
            var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
            String text = decoder.decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString();
            if (text.indexOf('\0') >= 0) return null;
            return VersionedTextSnapshot.of(text);
        } catch (IOException | SecurityException error) {
            return null;
        }
    }

    private static String trimLine(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    private static String cap(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit - 1) + "…";
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Location request state belongs to the EDT");
    }
}
