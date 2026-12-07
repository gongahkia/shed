package shed;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class LspClient {
    private static final int MAX_CODE_LENSES = 500;
    private static final int MAX_SELECTION_RANGE_DEPTH = 100;
    private static final int MAX_DOCUMENT_LINKS = 500;
    private static final int MAX_DOCUMENT_COLORS = 500;
    private static final int MAX_WORKSPACE_DIAGNOSTIC_REPORTS = 500;
    private static final int MAX_FOLDING_RANGES = 500;
    private static final List<String> STANDARD_SEMANTIC_TOKEN_TYPES = List.of(
        "namespace", "type", "class", "enum", "interface", "struct", "typeParameter", "parameter", "variable",
        "property", "enumMember", "event", "function", "method", "macro", "keyword", "modifier", "comment",
        "string", "number", "regexp", "operator", "decorator"
    );
    private static final List<String> STANDARD_SEMANTIC_TOKEN_MODIFIERS = List.of(
        "declaration", "definition", "readonly", "static", "deprecated", "abstract", "async", "modification",
        "documentation", "defaultLibrary"
    );

    enum DocumentSyncKind {
        NONE,
        FULL,
        INCREMENTAL
    }

    enum CompletionTriggerKind {
        INVOKED(1),
        TRIGGER_CHARACTER(2);

        private final int value;

        CompletionTriggerKind(int value) { this.value = value; }
    }

    public static class CompletionItem {
        private final String label;
        private final String detail;
        private final Integer kind;
        private final String documentation;
        private final String insertText;
        private final boolean snippet;
        private final List<CompletionTextEdit> textEdits;
        private final String filterText;
        private final String sortText;
        private final boolean preselect;
        private final List<String> commitCharacters;
        private final Map<String, Object> resolvePayload;

        public CompletionItem(String label, String detail, Integer kind) {
            this(label, detail, kind, "");
        }

        public CompletionItem(String label, String detail, Integer kind, String documentation) {
            this(label, detail, kind, documentation, label, false, List.of());
        }

        public CompletionItem(String label, String detail, Integer kind, String documentation, String insertText,
                              boolean snippet, List<CompletionTextEdit> textEdits) {
            this(label, detail, kind, documentation, insertText, snippet, textEdits, label, label, false, List.of(), Map.of());
        }

        private CompletionItem(String label, String detail, Integer kind, String documentation, String insertText,
                               boolean snippet, List<CompletionTextEdit> textEdits, String filterText, String sortText,
                               boolean preselect, List<String> commitCharacters, Map<String, Object> resolvePayload) {
            this.label = label;
            this.detail = detail == null ? "" : detail;
            this.kind = kind;
            this.documentation = documentation == null ? "" : documentation;
            this.insertText = insertText == null || insertText.isEmpty() ? label : insertText;
            this.snippet = snippet;
            this.textEdits = textEdits == null ? List.of() : List.copyOf(textEdits);
            this.filterText = filterText == null ? "" : filterText;
            this.sortText = sortText == null ? "" : sortText;
            this.preselect = preselect;
            this.commitCharacters = commitCharacters == null ? List.of() : List.copyOf(commitCharacters);
            this.resolvePayload = resolvePayload == null || resolvePayload.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(resolvePayload));
        }

        public String getLabel() {
            return label;
        }

        public String getDetail() {
            return detail;
        }

        public Integer getKind() {
            return kind;
        }

        public String getDocumentation() {
            return documentation;
        }

        public String getInsertText() {
            return insertText;
        }

        public boolean isSnippet() {
            return snippet;
        }

        public List<CompletionTextEdit> getTextEdits() {
            return textEdits;
        }

        public String getFilterText() { return filterText; }

        public String getSortText() { return sortText; }

        public boolean isPreselect() { return preselect; }

        public List<String> getCommitCharacters() { return commitCharacters; }

        Map<String, Object> getResolvePayload() { return resolvePayload; }

        @Override
        public String toString() {
            return detail.isBlank() ? label : label + " — " + detail;
        }
    }

    public static class CompletionTextEdit {
        private final int startLine;
        private final int startCharacter;
        private final int endLine;
        private final int endCharacter;
        private final String newText;

        public CompletionTextEdit(int startLine, int startCharacter, int endLine, int endCharacter, String newText) {
            this.startLine = startLine;
            this.startCharacter = startCharacter;
            this.endLine = endLine;
            this.endCharacter = endCharacter;
            this.newText = newText == null ? "" : newText;
        }

        public int getStartLine() { return startLine; }
        public int getStartCharacter() { return startCharacter; }
        public int getEndLine() { return endLine; }
        public int getEndCharacter() { return endCharacter; }
        public String getNewText() { return newText; }
    }

    public static class SignatureHelp {
        private final String label;
        private final String documentation;
        private final int activeParameter;

        public SignatureHelp(String label, String documentation, int activeParameter) {
            this.label = label == null ? "" : label;
            this.documentation = documentation == null ? "" : documentation;
            this.activeParameter = activeParameter;
        }

        public String getLabel() { return label; }
        public String getDocumentation() { return documentation; }
        public int getActiveParameter() { return activeParameter; }
    }

    public record SemanticToken(int line, int character, int length, int type) {
    }

    public record InlayHint(int line, int character, String label) {
    }

    public static class CodeLens {
        private final int line;
        private final int character;
        private final String title;
        private final String commandId;
        private final Object commandArguments;
        private final Map<String, Object> resolvePayload;

        private CodeLens(int line, int character, String title, String commandId, Object commandArguments,
                         Map<String, Object> resolvePayload) {
            this.line = line;
            this.character = character;
            this.title = title == null ? "" : title;
            this.commandId = commandId == null ? "" : commandId;
            this.commandArguments = commandArguments;
            this.resolvePayload = resolvePayload == null || resolvePayload.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(resolvePayload));
        }

        public int getLine() { return line; }
        public int getCharacter() { return character; }
        public String getTitle() { return title; }
        public String getCommandId() { return commandId; }
        public Object getCommandArguments() { return commandArguments; }
        public boolean hasCommand() { return !commandId.isBlank(); }
        Map<String, Object> getResolvePayload() { return resolvePayload; }
    }

    public record SelectionRange(int startLine, int startCharacter, int endLine, int endCharacter) {
    }

    public static class DocumentLink {
        private final int startLine;
        private final int startCharacter;
        private final int endLine;
        private final int endCharacter;
        private final String target;
        private final String tooltip;
        private final Map<String, Object> resolvePayload;

        private DocumentLink(int startLine, int startCharacter, int endLine, int endCharacter, String target, String tooltip,
                             Map<String, Object> resolvePayload) {
            this.startLine = startLine;
            this.startCharacter = startCharacter;
            this.endLine = endLine;
            this.endCharacter = endCharacter;
            this.target = target == null ? "" : target;
            this.tooltip = tooltip == null ? "" : tooltip;
            this.resolvePayload = resolvePayload == null || resolvePayload.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(resolvePayload));
        }

        public int getStartLine() { return startLine; }
        public int getStartCharacter() { return startCharacter; }
        public int getEndLine() { return endLine; }
        public int getEndCharacter() { return endCharacter; }
        public String getTarget() { return target; }
        public String getTooltip() { return tooltip; }
        public boolean hasTarget() { return !target.isBlank(); }
        Map<String, Object> getResolvePayload() { return resolvePayload; }
    }

    public record DocumentColor(int startLine, int startCharacter, int endLine, int endCharacter,
                                double red, double green, double blue, double alpha) {
        public String hexValue() {
            return String.format("#%02X%02X%02X%02X", component(red), component(green), component(blue), component(alpha));
        }

        private static int component(double value) {
            return (int) Math.round(Math.max(0.0, Math.min(1.0, value)) * 255.0);
        }
    }

    public record FoldingRange(int startLine, int endLine, int startCharacter, int endCharacter, String kind) {
    }

    public record DocumentHighlight(int startLine, int startCharacter, int endLine, int endCharacter, int kind) {
    }

    public static class Location {
        private final String uri;
        private final int line;
        private final int character;

        public Location(String uri, int line, int character) {
            this.uri = uri;
            this.line = line;
            this.character = character;
        }

        public String getUri() {
            return uri;
        }

        public int getLine() {
            return line;
        }

        public int getCharacter() {
            return character;
        }
    }

    public static class HierarchyItem {
        private final String name;
        private final String detail;
        private final int kind;
        private final String uri;
        private final int line;
        private final int character;
        private final Map<String, Object> payload;

        private HierarchyItem(String name, String detail, int kind, String uri, int line, int character, Map<String, Object> payload) {
            this.name = name == null ? "" : name;
            this.detail = detail == null ? "" : detail;
            this.kind = Math.max(0, kind);
            this.uri = uri == null ? "" : uri;
            this.line = Math.max(0, line);
            this.character = Math.max(0, character);
            this.payload = payload == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
        }

        public String getName() { return name; }
        public String getDetail() { return detail; }
        public int getKind() { return kind; }
        public String getUri() { return uri; }
        public int getLine() { return line; }
        public int getCharacter() { return character; }
        Map<String, Object> requestPayload() { return payload; }
        @Override public String toString() { return detail.isBlank() ? name : name + " — " + detail; }
    }

    public record CallHierarchyCall(HierarchyItem item) { }

    public static class Diagnostic {
        private final int line;
        private final int character;
        private final int endLine;
        private final int endCharacter;
        private final int severity;
        private final String message;
        private final Map<String, Object> context;

        public Diagnostic(int line, int character, int severity, String message) {
            this(line, character, line, character + 1, severity, message);
        }

        public Diagnostic(int line, int character, int endLine, int endCharacter, int severity, String message) {
            this(line, character, endLine, endCharacter, severity, message, Map.of());
        }

        private Diagnostic(int line, int character, int endLine, int endCharacter, int severity, String message,
                           Map<String, Object> context) {
            this.line = line;
            this.character = character;
            this.endLine = Math.max(line, endLine);
            this.endCharacter = Math.max(0, endCharacter);
            this.severity = severity;
            this.message = message;
            this.context = context;
        }

        public int getLine() {
            return line;
        }

        public int getCharacter() {
            return character;
        }

        public int getEndLine() { return endLine; }

        public int getEndCharacter() { return endCharacter; }

        public int getSeverity() {
            return severity;
        }

        public String getMessage() {
            return message;
        }

        Map<String, Object> codeActionPayload() {
            var payload = new LinkedHashMap<>(context);
            payload.put("range", Map.of("start", Map.of("line", line, "character", character),
                "end", Map.of("line", endLine, "character", endCharacter)));
            payload.put("severity", severity);
            payload.put("message", message);
            return payload;
        }
    }

    public static class NavigationSymbol {
        private final String name;
        private final String detail;
        private final int kind;
        private final String uri;
        private final int line;
        private final int character;
        private final int level;

        public NavigationSymbol(String name, String detail, int kind, String uri, int line, int character, int level) {
            this.name = name == null ? "" : name;
            this.detail = detail == null ? "" : detail;
            this.kind = kind;
            this.uri = uri == null ? "" : uri;
            this.line = Math.max(0, line);
            this.character = Math.max(0, character);
            this.level = Math.max(1, level);
        }

        public String getName() { return name; }
        public String getDetail() { return detail; }
        public int getKind() { return kind; }
        public String getUri() { return uri; }
        public int getLine() { return line; }
        public int getCharacter() { return character; }
        public int getLevel() { return level; }
    }

    public static class TextEdit {
        private final String uri;
        private final int startLine;
        private final int startCharacter;
        private final int endLine;
        private final int endCharacter;
        private final String newText;
        private final Integer documentVersion;

        public TextEdit(String uri, int startLine, int startCharacter, int endLine, int endCharacter, String newText) {
            this(uri, startLine, startCharacter, endLine, endCharacter, newText, null);
        }

        public TextEdit(String uri, int startLine, int startCharacter, int endLine, int endCharacter, String newText, Integer documentVersion) {
            this.uri = uri;
            this.startLine = startLine;
            this.startCharacter = startCharacter;
            this.endLine = endLine;
            this.endCharacter = endCharacter;
            this.newText = newText == null ? "" : newText;
            this.documentVersion = documentVersion;
        }

        public String getUri() {
            return uri;
        }

        public int getStartLine() {
            return startLine;
        }

        public int getStartCharacter() {
            return startCharacter;
        }

        public int getEndLine() {
            return endLine;
        }

        public int getEndCharacter() {
            return endCharacter;
        }

        public String getNewText() {
            return newText;
        }

        public Integer getDocumentVersion() {
            return documentVersion;
        }
    }

    public static class WorkspaceEditOperation {
        public enum Kind {
            TEXT_EDIT,
            CREATE,
            RENAME,
            DELETE
        }

        private final Kind kind;
        private final TextEdit textEdit;
        private final String uri;
        private final String oldUri;
        private final String newUri;
        private final boolean overwrite;
        private final boolean ignoreIfExists;
        private final boolean recursive;
        private final boolean ignoreIfNotExists;

        private WorkspaceEditOperation(Kind kind, TextEdit textEdit, String uri, String oldUri, String newUri, boolean overwrite, boolean ignoreIfExists, boolean recursive, boolean ignoreIfNotExists) {
            this.kind = kind;
            this.textEdit = textEdit;
            this.uri = uri;
            this.oldUri = oldUri;
            this.newUri = newUri;
            this.overwrite = overwrite;
            this.ignoreIfExists = ignoreIfExists;
            this.recursive = recursive;
            this.ignoreIfNotExists = ignoreIfNotExists;
        }

        public static WorkspaceEditOperation textEdit(TextEdit edit) {
            return new WorkspaceEditOperation(Kind.TEXT_EDIT, edit, edit == null ? null : edit.getUri(), null, null, false, false, false, false);
        }

        public static WorkspaceEditOperation create(String uri, boolean overwrite, boolean ignoreIfExists) {
            return new WorkspaceEditOperation(Kind.CREATE, null, uri, null, null, overwrite, ignoreIfExists, false, false);
        }

        public static WorkspaceEditOperation rename(String oldUri, String newUri, boolean overwrite, boolean ignoreIfExists) {
            return new WorkspaceEditOperation(Kind.RENAME, null, null, oldUri, newUri, overwrite, ignoreIfExists, false, false);
        }

        public static WorkspaceEditOperation delete(String uri, boolean recursive, boolean ignoreIfNotExists) {
            return new WorkspaceEditOperation(Kind.DELETE, null, uri, null, null, false, false, recursive, ignoreIfNotExists);
        }

        public Kind getKind() {
            return kind;
        }

        public TextEdit getTextEdit() {
            return textEdit;
        }

        public String getUri() {
            return uri;
        }

        public String getOldUri() {
            return oldUri;
        }

        public String getNewUri() {
            return newUri;
        }

        public boolean isOverwrite() {
            return overwrite;
        }

        public boolean isIgnoreIfExists() {
            return ignoreIfExists;
        }

        public boolean isRecursive() {
            return recursive;
        }

        public boolean isIgnoreIfNotExists() {
            return ignoreIfNotExists;
        }
    }

    public interface WorkspaceEditHandler {
        WorkspaceEditResponse applyWorkspaceEdit(String label, List<WorkspaceEditOperation> operations);
    }

    public static class WorkspaceEditResponse {
        private final boolean applied;
        private final String failureReason;

        public WorkspaceEditResponse(boolean applied, String failureReason) {
            this.applied = applied;
            this.failureReason = failureReason == null ? "" : failureReason;
        }

        public boolean isApplied() {
            return applied;
        }

        public String getFailureReason() {
            return failureReason;
        }
    }

    public static class CodeAction {
        private final String title;
        private final String kind;
        private final boolean preferred;
        private final List<WorkspaceEditOperation> operations;
        private final String commandId;
        private final Object commandArguments;

        public CodeAction(String title, String kind, boolean preferred, List<WorkspaceEditOperation> operations, String commandId, Object commandArguments) {
            this.title = title == null ? "" : title;
            this.kind = kind == null ? "" : kind;
            this.preferred = preferred;
            this.operations = operations == null ? List.of() : new ArrayList<>(operations);
            this.commandId = commandId == null ? "" : commandId;
            this.commandArguments = commandArguments;
        }

        public String getTitle() {
            return title;
        }

        public String getKind() {
            return kind;
        }

        public boolean isPreferred() {
            return preferred;
        }

        public List<TextEdit> getEdits() {
            List<TextEdit> edits = new ArrayList<>();
            for (WorkspaceEditOperation operation : operations) {
                if (operation != null && operation.getKind() == WorkspaceEditOperation.Kind.TEXT_EDIT && operation.getTextEdit() != null) {
                    edits.add(operation.getTextEdit());
                }
            }
            return new ArrayList<>(edits);
        }

        public List<WorkspaceEditOperation> getOperations() {
            return new ArrayList<>(operations);
        }

        public String getCommandId() {
            return commandId;
        }

        public Object getCommandArguments() {
            return commandArguments;
        }
    }

    private final Process process;
    private final BufferedOutputStream stdin;
    private final ThreadPoolExecutor writer = serialExecutor("shed-lsp-writer", 256);
    private final ThreadPoolExecutor serverRequests = serialExecutor("shed-lsp-server-requests", 32);
    private final Map<Integer, PendingRequest> pendingReplies = new ConcurrentHashMap<>();
    private final Semaphore requestSlots = new Semaphore(128);
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicInteger requestIds = new AtomicInteger();

    record DiagnosticReport(Integer version, List<Diagnostic> entries, long receivedNanos, long freshnessNanos) { }
    private final Map<String, DiagnosticReport> diagnostics;
    private final Map<String, Integer> diagnosticDocumentVersions = new ConcurrentHashMap<>();
    private record PullDiagnosticReport(String id, List<Diagnostic> entries) { }
    private final Map<String, PullDiagnosticReport> pullDiagnosticReports;
    private final LspFeatureSettings featureSettings;
    private volatile WorkspaceEditHandler workspaceEditHandler;
    private volatile Runnable diagnosticsChangedHandler;
    private volatile boolean initialized;
    private LspCapabilityModel capabilityModel;
    private DocumentSyncKind documentSyncKind;
    private List<String> semanticTokenTypes;
    private Set<String> completionTriggerCharacters;
    private boolean completionResolveSupported;
    private boolean codeLensResolveSupported;
    private boolean documentLinkResolveSupported;

    public LspClient(String command, String[] args, Path rootPath) throws IOException {
        this(command, args, rootPath, LspFeatureSettings.defaults());
    }

    LspClient(String command, String[] args, Path rootPath, LspFeatureSettings featureSettings) throws IOException {
        this(commandLine(command, args), rootPath, localRootUri(rootPath), featureSettings, Map.of());
    }

    LspClient(List<String> commandLine, Path rootPath, String rootUri, LspFeatureSettings featureSettings) throws IOException {
        this(commandLine, rootPath, rootUri, featureSettings, Map.of());
    }

    LspClient(String command, String[] args, Path rootPath, LspFeatureSettings featureSettings, Map<String, String> environment) throws IOException {
        this(commandLine(command, args), rootPath, localRootUri(rootPath), featureSettings, environment);
    }

    LspClient(List<String> commandLine, Path rootPath, String rootUri, LspFeatureSettings featureSettings,
              Map<String, String> environment) throws IOException {
        this(startProcess(commandLine, rootPath, rootUri, environment), rootUri, featureSettings);
    }

    LspClient(String command, String[] args, Path rootPath, LspFeatureSettings featureSettings,
              Map<String, String> environment, long initializeTimeoutMillis) throws IOException {
        this(startProcess(commandLine(command, args), rootPath, localRootUri(rootPath), environment),
            localRootUri(rootPath), featureSettings, initializeTimeoutMillis);
    }

    private static Process startProcess(List<String> commandLine, Path rootPath, String rootUri,
                                        Map<String, String> environment) throws IOException {
        if (rootPath == null || rootUri == null || rootUri.isBlank()) throw new IOException("LSP workspace root is required");
        List<String> invocation = commandLine == null ? List.of() : List.copyOf(commandLine);
        if (invocation.isEmpty() || invocation.getFirst() == null || invocation.getFirst().isBlank()) throw new IOException("LSP command is required");
        for (String argument : invocation) {
            if (argument == null || argument.indexOf('\0') >= 0 || argument.indexOf('\n') >= 0 || argument.indexOf('\r') >= 0) {
                throw new IOException("LSP command contains an invalid argument");
            }
        }

        ProcessBuilder processBuilder = new ProcessBuilder(invocation);
        processBuilder.directory(rootPath.toFile());
        if (environment != null && !environment.isEmpty()) processBuilder.environment().putAll(environment);
        return processBuilder.start();
    }

    LspClient(Process process, String rootUri, LspFeatureSettings featureSettings) throws IOException {
        this(process, rootUri, featureSettings, 5_000L);
    }

    LspClient(Process process, String rootUri, LspFeatureSettings featureSettings, long initializeTimeoutMillis) throws IOException {
        this.process = java.util.Objects.requireNonNull(process);
        this.stdin = new BufferedOutputStream(process.getOutputStream());
        this.diagnostics = new ConcurrentHashMap<>();
        this.pullDiagnosticReports = new ConcurrentHashMap<>();
        this.featureSettings = featureSettings == null ? LspFeatureSettings.defaults() : featureSettings;
        this.initialized = false;
        this.capabilityModel = LspCapabilityModel.uninitialized();
        this.documentSyncKind = DocumentSyncKind.FULL;
        this.semanticTokenTypes = List.of();
        this.completionTriggerCharacters = Set.of();
        this.completionResolveSupported = false;
        this.codeLensResolveSupported = false;
        this.documentLinkResolveSupported = false;
        startReaderThread();
        try {
            initialize(rootUri, initializeTimeoutMillis);
        } catch (IOException | RuntimeException failure) {
            closeTransport();
            throw failure;
        }
    }

    private static List<String> commandLine(String command, String[] args) {
        List<String> commandLine = new ArrayList<>();
        if (command != null && !command.isBlank()) commandLine.add(command);
        if (args != null) {
            for (String arg : args) {
                if (arg != null && !arg.isBlank()) {
                    commandLine.add(arg);
                }
            }
        }
        return List.copyOf(commandLine);
    }

    private static String localRootUri(Path rootPath) throws IOException {
        if (rootPath == null) throw new IOException("LSP workspace root is required");
        return rootPath.toAbsolutePath().normalize().toUri().toString();
    }

    public void setWorkspaceEditHandler(WorkspaceEditHandler workspaceEditHandler) {
        this.workspaceEditHandler = workspaceEditHandler;
    }

    public void setDiagnosticsChangedHandler(Runnable diagnosticsChangedHandler) {
        this.diagnosticsChangedHandler = diagnosticsChangedHandler;
    }

    public boolean isAlive() {
        return initialized && !stopping.get() && !closed.get() && process.isAlive();
    }

    public boolean supports(LspCapability capability) {
        return capabilityModel.allows(capability);
    }

    public String capabilityUnavailableReason(LspCapability capability) {
        return capabilityModel.unavailableReason(capability);
    }

    public LspCapabilityModel.Availability capabilityAvailability(LspCapability capability) {
        return capabilityModel.availability(capability);
    }

    public void didOpen(String uri, String languageId, String text) {
        didOpen(uri, languageId, text, 1);
    }

    void didOpen(String uri, String languageId, String text, int version) {
        synchronized (diagnostics) {
            diagnosticDocumentVersions.put(uri, version);
            diagnostics.remove(uri);
            pullDiagnosticReports.remove(uri);
        }
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        textDocument.put("languageId", languageId);
        textDocument.put("version", version);
        textDocument.put("text", text);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        sendNotification("textDocument/didOpen", params);
    }

    public void didChange(String uri, int version, String text) {
        didChange(uri, version, List.of(), text);
    }

    public void didChange(String uri, int version, List<LspDocumentChange> changes, String fullText) {
        if (documentSyncKind == DocumentSyncKind.NONE) {
            return;
        }
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        textDocument.put("version", version);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        if (documentSyncKind == DocumentSyncKind.INCREMENTAL && changes != null && !changes.isEmpty()) {
            List<Map<String, Object>> contentChanges = new ArrayList<>();
            for (LspDocumentChange change : changes) {
                Map<String, Object> range = new LinkedHashMap<>();
                range.put("start", Map.of("line", change.startLine(), "character", change.startCharacter()));
                range.put("end", Map.of("line", change.endLine(), "character", change.endCharacter()));
                Map<String, Object> content = new LinkedHashMap<>();
                content.put("range", range);
                content.put("text", change.text());
                contentChanges.add(content);
            }
            params.put("contentChanges", contentChanges);
        } else {
            params.put("contentChanges", List.of(Map.of("text", fullText == null ? "" : fullText)));
        }
        synchronized (diagnostics) {
            diagnosticDocumentVersions.put(uri, version);
            diagnostics.remove(uri);
        }
        sendNotification("textDocument/didChange", params);
    }

    DocumentSyncKind documentSyncKind() {
        return documentSyncKind;
    }

    String semanticTokenTypeName(int type) {
        return type >= 0 && type < semanticTokenTypes.size() ? semanticTokenTypes.get(type) : "";
    }

    public void didSave(String uri) {
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        sendNotification("textDocument/didSave", params);
    }

    public void didClose(String uri) {
        synchronized (diagnostics) {
            diagnosticDocumentVersions.remove(uri);
            diagnostics.remove(uri);
            pullDiagnosticReports.remove(uri);
        }
        sendNotification("textDocument/didClose", Map.of("textDocument", Map.of("uri", uri)));
    }

    public List<CompletionItem> completion(String uri, int line, int character) {
        return completion(uri, line, character, CompletionTriggerKind.INVOKED, null);
    }

    public List<CompletionItem> completion(String uri, int line, int character, CompletionTriggerKind triggerKind,
                                           Character triggerCharacter) {
        return completion(uri, line, character, triggerKind, triggerCharacter, null);
    }

    List<CompletionItem> completion(String uri, int line, int character, CompletionTriggerKind triggerKind,
                                    Character triggerCharacter, java.util.function.BiConsumer<Long, Long> timing) {
        if (!supports(LspCapability.COMPLETION)) {
            return List.of();
        }
        Map<String, Object> params = completionParameters(uri, line, character, triggerKind, triggerCharacter);
        Map<String, Object> response = sendRequest("textDocument/completion", params, 2000L, timing);
        if (response == null) {
            return List.of();
        }

        return parseCompletionItems(response.get("result"));
    }

    static Map<String, Object> completionParameters(String uri, int line, int character, CompletionTriggerKind triggerKind,
                                                      Character triggerCharacter) {
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);

        Map<String, Object> position = new LinkedHashMap<>();
        position.put("line", line);
        position.put("character", character);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        params.put("position", position);
        Map<String, Object> context = new LinkedHashMap<>();
        CompletionTriggerKind resolvedKind = triggerKind == null ? CompletionTriggerKind.INVOKED : triggerKind;
        context.put("triggerKind", resolvedKind.value);
        if (resolvedKind == CompletionTriggerKind.TRIGGER_CHARACTER && triggerCharacter != null) {
            context.put("triggerCharacter", String.valueOf(triggerCharacter));
        }
        params.put("context", context);
        return params;
    }

    static List<CompletionItem> parseCompletionItems(Object result) {
        List<Object> items = MiniJson.asArray(result);
        if (items == null) {
            Map<String, Object> resultObject = MiniJson.asObject(result);
            items = resultObject == null ? null : MiniJson.asArray(resultObject.get("items"));
        }
        if (items == null) {
            return List.of();
        }

        List<CompletionItem> completions = new ArrayList<>();
        for (Object item : items) {
            Map<String, Object> itemObject = MiniJson.asObject(item);
            CompletionItem completion = parseCompletionItem(itemObject);
            if (completion != null) completions.add(completion);
        }
        return completions;
    }

    private static CompletionItem parseCompletionItem(Map<String, Object> itemObject) {
        if (itemObject == null) return null;
        String label = MiniJson.asString(itemObject.get("label"));
        if (label == null || label.isEmpty()) return null;
        String detail = completionDetail(itemObject);
        Integer kind = MiniJson.asInt(itemObject.get("kind"));
        String insertText = MiniJson.asString(itemObject.get("insertText"));
        Integer insertTextFormat = MiniJson.asInt(itemObject.get("insertTextFormat"));
        String filterText = MiniJson.asString(itemObject.get("filterText"));
        String sortText = MiniJson.asString(itemObject.get("sortText"));
        boolean preselect = Boolean.TRUE.equals(itemObject.get("preselect"));
        return new CompletionItem(label, detail, kind, completionDocumentation(itemObject.get("documentation")),
            insertText == null ? label : insertText, Integer.valueOf(2).equals(insertTextFormat), completionTextEdits(itemObject),
            filterText == null ? label : filterText, sortText == null ? "" : sortText, preselect,
            completionStringList(itemObject.get("commitCharacters")), itemObject);
    }

    private static String completionDetail(Map<String, Object> itemObject) {
        String detail = MiniJson.asString(itemObject.get("detail"));
        Map<String, Object> labelDetails = MiniJson.asObject(itemObject.get("labelDetails"));
        String labelDetail = MiniJson.asString(labelDetails == null ? null : labelDetails.get("detail"));
        String description = MiniJson.asString(labelDetails == null ? null : labelDetails.get("description"));
        if (detail == null || detail.isBlank()) detail = labelDetail;
        if (description == null || description.isBlank()) return detail;
        if (detail == null || detail.isBlank()) return description;
        return detail.contains(description) ? detail : detail + " — " + description;
    }

    private static List<String> completionStringList(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        List<String> parsed = new ArrayList<>();
        for (Object candidate : values) {
            String text = MiniJson.asString(candidate);
            if (text != null && !text.isEmpty()) parsed.add(text);
        }
        return List.copyOf(parsed);
    }

    public boolean isCompletionTriggerCharacter(char character) {
        return completionTriggerCharacters.contains(String.valueOf(character));
    }

    public boolean supportsCompletionResolve() { return completionResolveSupported; }

    public CompletionItem resolveCompletionItem(CompletionItem item) {
        if (item == null || !completionResolveSupported || item.getResolvePayload().isEmpty()) return item;
        Map<String, Object> response = sendRequest("completionItem/resolve", item.getResolvePayload(), 2000L);
        if (response == null) return item;
        CompletionItem resolved = parseCompletionItem(MiniJson.asObject(response.get("result")));
        return resolved == null ? item : resolved;
    }

    private static String completionDocumentation(Object documentation) {
        String text = MiniJson.asString(documentation);
        if (text != null) {
            return text;
        }
        Map<String, Object> markup = MiniJson.asObject(documentation);
        String value = MiniJson.asString(markup == null ? null : markup.get("value"));
        return value == null ? "" : value;
    }

    private static List<CompletionTextEdit> completionTextEdits(Map<String, Object> item) {
        List<CompletionTextEdit> edits = new ArrayList<>();
        CompletionTextEdit primary = completionTextEdit(item == null ? null : MiniJson.asObject(item.get("textEdit")));
        if (primary != null) edits.add(primary);
        List<Object> additional = MiniJson.asArray(item == null ? null : item.get("additionalTextEdits"));
        if (additional != null) {
            for (Object value : additional) {
                CompletionTextEdit edit = completionTextEdit(MiniJson.asObject(value));
                if (edit != null) edits.add(edit);
            }
        }
        return edits;
    }

    private static CompletionTextEdit completionTextEdit(Map<String, Object> edit) {
        if (edit == null) return null;
        Map<String, Object> range = MiniJson.asObject(edit.get("range"));
        if (range == null) range = MiniJson.asObject(edit.get("replace"));
        Map<String, Object> start = range == null ? null : MiniJson.asObject(range.get("start"));
        Map<String, Object> end = range == null ? null : MiniJson.asObject(range.get("end"));
        Integer startLine = start == null ? null : MiniJson.asInt(start.get("line"));
        Integer startCharacter = start == null ? null : MiniJson.asInt(start.get("character"));
        Integer endLine = end == null ? null : MiniJson.asInt(end.get("line"));
        Integer endCharacter = end == null ? null : MiniJson.asInt(end.get("character"));
        String newText = MiniJson.asString(edit.get("newText"));
        if (startLine == null || startCharacter == null || endLine == null || endCharacter == null || newText == null) return null;
        return new CompletionTextEdit(startLine, startCharacter, endLine, endCharacter, newText);
    }

    public String hover(String uri, int line, int character) {
        if (!supports(LspCapability.HOVER)) {
            return null;
        }
        Map<String, Object> response = sendTextDocumentPositionRequest("textDocument/hover", uri, line, character, 2000L);
        if (response == null) {
            return null;
        }
        Map<String, Object> result = MiniJson.asObject(response.get("result"));
        if (result == null) {
            return null;
        }
        Object contents = result.get("contents");
        String simple = MiniJson.asString(contents);
        if (simple != null) {
            return simple;
        }
        Map<String, Object> contentObject = MiniJson.asObject(contents);
        if (contentObject != null) {
            return MiniJson.asString(contentObject.get("value"));
        }
        List<Object> contentList = MiniJson.asArray(contents);
        if (contentList == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (Object item : contentList) {
            String part = MiniJson.asString(item);
            if (part != null) {
                parts.add(part);
                continue;
            }
            Map<String, Object> itemObject = MiniJson.asObject(item);
            if (itemObject != null) {
                String value = MiniJson.asString(itemObject.get("value"));
                if (value != null) {
                    parts.add(value);
                }
            }
        }
        return parts.isEmpty() ? null : String.join("\n", parts);
    }

    public SignatureHelp signatureHelp(String uri, int line, int character) {
        if (!supports(LspCapability.SIGNATURE_HELP)) return null;
        Map<String, Object> response = sendTextDocumentPositionRequest("textDocument/signatureHelp", uri, line, character, 2000L);
        return parseSignatureHelp(response == null ? null : response.get("result"));
    }

    static SignatureHelp parseSignatureHelp(Object value) {
        Map<String, Object> result = MiniJson.asObject(value);
        List<Object> signatures = result == null ? null : MiniJson.asArray(result.get("signatures"));
        if (signatures == null || signatures.isEmpty()) return null;
        Integer activeSignature = MiniJson.asInt(result.get("activeSignature"));
        int index = activeSignature == null ? 0 : Math.max(0, Math.min(activeSignature, signatures.size() - 1));
        Map<String, Object> signature = MiniJson.asObject(signatures.get(index));
        String label = MiniJson.asString(signature == null ? null : signature.get("label"));
        if (label == null || label.isBlank()) return null;
        Integer activeParameter = MiniJson.asInt(result.get("activeParameter"));
        return new SignatureHelp(label, completionDocumentation(signature.get("documentation")), activeParameter == null ? -1 : activeParameter);
    }

    public List<SemanticToken> semanticTokens(String uri) {
        if (!supports(LspCapability.SEMANTIC_TOKENS)) return List.of();
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        Map<String, Object> response = sendRequest("textDocument/semanticTokens/full", params, 2500L);
        return parseSemanticTokens(response == null ? null : response.get("result"));
    }

    static List<SemanticToken> parseSemanticTokens(Object value) {
        Map<String, Object> result = MiniJson.asObject(value);
        List<Object> data = MiniJson.asArray(result == null ? null : result.get("data"));
        if (data == null || data.size() % 5 != 0) return List.of();
        List<SemanticToken> tokens = new ArrayList<>();
        int line = 0;
        int character = 0;
        for (int i = 0; i < data.size(); i += 5) {
            Integer lineDelta = MiniJson.asInt(data.get(i));
            Integer characterDelta = MiniJson.asInt(data.get(i + 1));
            Integer length = MiniJson.asInt(data.get(i + 2));
            Integer type = MiniJson.asInt(data.get(i + 3));
            if (lineDelta == null || characterDelta == null || length == null || type == null || lineDelta < 0 || characterDelta < 0 || length < 0) return List.of();
            line += lineDelta;
            character = lineDelta == 0 ? character + characterDelta : characterDelta;
            tokens.add(new SemanticToken(line, character, length, type));
        }
        return tokens;
    }

    public List<InlayHint> inlayHints(String uri, int endLine, int endCharacter) {
        if (!supports(LspCapability.INLAY_HINTS)) return List.of();
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> end = new LinkedHashMap<>();
        end.put("line", Math.max(0, endLine));
        end.put("character", Math.max(0, endCharacter));
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("start", Map.of("line", 0, "character", 0));
        range.put("end", end);
        Map<String, Object> response = sendRequest("textDocument/inlayHint", Map.of("textDocument", textDocument, "range", range), 2500L);
        return parseInlayHints(response == null ? null : response.get("result"));
    }

    static List<InlayHint> parseInlayHints(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null) return List.of();
        List<InlayHint> hints = new ArrayList<>();
        for (Object valueItem : values) {
            Map<String, Object> hint = MiniJson.asObject(valueItem);
            Map<String, Object> position = hint == null ? null : MiniJson.asObject(hint.get("position"));
            Integer line = position == null ? null : MiniJson.asInt(position.get("line"));
            Integer character = position == null ? null : MiniJson.asInt(position.get("character"));
            String label = MiniJson.asString(hint == null ? null : hint.get("label"));
            if (label == null) {
                List<Object> parts = MiniJson.asArray(hint == null ? null : hint.get("label"));
                StringBuilder joined = new StringBuilder();
                if (parts != null) for (Object part : parts) joined.append(MiniJson.asString(MiniJson.asObject(part) == null ? part : MiniJson.asObject(part).get("value")));
                label = joined.toString();
            }
            if (line != null && character != null && label != null && !label.isBlank()) hints.add(new InlayHint(line, character, label));
        }
        return hints;
    }

    public List<CodeLens> codeLenses(String uri) {
        if (!supports(LspCapability.CODE_LENS) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("textDocument/codeLens", Map.of("textDocument", Map.of("uri", uri)), 2500L);
        List<CodeLens> lenses = parseCodeLenses(response == null ? null : response.get("result"));
        if (!codeLensResolveSupported || lenses.isEmpty()) return lenses;
        List<CodeLens> resolved = new ArrayList<>(lenses.size());
        for (CodeLens lens : lenses) {
            resolved.add(lens.hasCommand() ? lens : resolveCodeLens(lens));
        }
        return List.copyOf(resolved);
    }

    static List<CodeLens> parseCodeLenses(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        List<CodeLens> lenses = new ArrayList<>();
        for (Object valueItem : values) {
            if (lenses.size() >= MAX_CODE_LENSES) break;
            CodeLens lens = parseCodeLens(MiniJson.asObject(valueItem));
            if (lens != null) lenses.add(lens);
        }
        return List.copyOf(lenses);
    }

    private CodeLens resolveCodeLens(CodeLens lens) {
        if (lens == null || lens.hasCommand() || lens.getResolvePayload().isEmpty()) return lens;
        Map<String, Object> response = sendRequest("codeLens/resolve", lens.getResolvePayload(), 2500L);
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        if (result == null) return lens;
        Map<String, Object> merged = new LinkedHashMap<>(lens.getResolvePayload());
        merged.putAll(result);
        CodeLens resolved = parseCodeLens(merged);
        return resolved == null ? lens : resolved;
    }

    private static CodeLens parseCodeLens(Map<String, Object> lens) {
        Map<String, Object> range = MiniJson.asObject(lens == null ? null : lens.get("range"));
        Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
        Map<String, Object> end = MiniJson.asObject(range == null ? null : range.get("end"));
        Integer line = MiniJson.asInt(start == null ? null : start.get("line"));
        Integer character = MiniJson.asInt(start == null ? null : start.get("character"));
        Integer endLine = MiniJson.asInt(end == null ? null : end.get("line"));
        Integer endCharacter = MiniJson.asInt(end == null ? null : end.get("character"));
        if (line == null || character == null || endLine == null || endCharacter == null || line < 0 || character < 0
            || endLine < 0 || endCharacter < 0 || endLine < line || (endLine.equals(line) && endCharacter < character)) return null;
        Map<String, Object> command = MiniJson.asObject(lens.get("command"));
        String title = MiniJson.asString(command == null ? null : command.get("title"));
        String commandId = MiniJson.asString(command == null ? null : command.get("command"));
        return new CodeLens(line, character, title, commandId, command == null ? null : command.get("arguments"), lens);
    }

    public List<SelectionRange> selectionRanges(String uri, int line, int character) {
        if (!supports(LspCapability.SELECTION_RANGES) || uri == null || uri.isBlank() || line < 0 || character < 0) return List.of();
        Map<String, Object> position = Map.of("line", line, "character", character);
        Map<String, Object> params = Map.of("textDocument", Map.of("uri", uri), "positions", List.of(position));
        Map<String, Object> response = sendRequest("textDocument/selectionRange", params, 2500L);
        return parseSelectionRanges(response == null ? null : response.get("result"));
    }

    static List<SelectionRange> parseSelectionRanges(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        return parseSelectionRangeChain(MiniJson.asObject(values.getFirst()));
    }

    private static List<SelectionRange> parseSelectionRangeChain(Map<String, Object> value) {
        List<SelectionRange> ranges = new ArrayList<>();
        Map<String, Object> current = value;
        SelectionRange child = null;
        while (current != null && ranges.size() < MAX_SELECTION_RANGE_DEPTH) {
            SelectionRange range = parseSelectionRange(current);
            if (range == null || (child != null && !contains(range, child))) break;
            ranges.add(range);
            child = range;
            current = MiniJson.asObject(current.get("parent"));
        }
        return List.copyOf(ranges);
    }

    private static SelectionRange parseSelectionRange(Map<String, Object> value) {
        Map<String, Object> range = MiniJson.asObject(value == null ? null : value.get("range"));
        Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
        Map<String, Object> end = MiniJson.asObject(range == null ? null : range.get("end"));
        Integer startLine = MiniJson.asInt(start == null ? null : start.get("line"));
        Integer startCharacter = MiniJson.asInt(start == null ? null : start.get("character"));
        Integer endLine = MiniJson.asInt(end == null ? null : end.get("line"));
        Integer endCharacter = MiniJson.asInt(end == null ? null : end.get("character"));
        if (startLine == null || startCharacter == null || endLine == null || endCharacter == null || startLine < 0 || startCharacter < 0
            || endLine < 0 || endCharacter < 0 || endLine < startLine || (endLine.equals(startLine) && endCharacter < startCharacter)) return null;
        return new SelectionRange(startLine, startCharacter, endLine, endCharacter);
    }

    private static boolean contains(SelectionRange outer, SelectionRange inner) {
        return comparePosition(outer.startLine(), outer.startCharacter(), inner.startLine(), inner.startCharacter()) <= 0
            && comparePosition(outer.endLine(), outer.endCharacter(), inner.endLine(), inner.endCharacter()) >= 0;
    }

    private static int comparePosition(int leftLine, int leftCharacter, int rightLine, int rightCharacter) {
        int line = Integer.compare(leftLine, rightLine);
        return line == 0 ? Integer.compare(leftCharacter, rightCharacter) : line;
    }

    public List<DocumentLink> documentLinks(String uri) {
        if (!supports(LspCapability.DOCUMENT_LINKS) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("textDocument/documentLink", Map.of("textDocument", Map.of("uri", uri)), 2500L);
        List<DocumentLink> links = parseDocumentLinks(response == null ? null : response.get("result"));
        if (!documentLinkResolveSupported || links.isEmpty()) return links;
        List<DocumentLink> resolved = new ArrayList<>(links.size());
        for (DocumentLink link : links) {
            resolved.add(link.hasTarget() ? link : resolveDocumentLink(link));
        }
        return List.copyOf(resolved);
    }

    static List<DocumentLink> parseDocumentLinks(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        List<DocumentLink> links = new ArrayList<>();
        for (Object valueItem : values) {
            if (links.size() >= MAX_DOCUMENT_LINKS) break;
            DocumentLink link = parseDocumentLink(MiniJson.asObject(valueItem));
            if (link != null) links.add(link);
        }
        return List.copyOf(links);
    }

    private DocumentLink resolveDocumentLink(DocumentLink link) {
        if (link == null || link.hasTarget() || link.getResolvePayload().isEmpty()) return link;
        Map<String, Object> response = sendRequest("documentLink/resolve", link.getResolvePayload(), 2500L);
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        if (result == null) return link;
        Map<String, Object> merged = new LinkedHashMap<>(link.getResolvePayload());
        merged.putAll(result);
        DocumentLink resolved = parseDocumentLink(merged);
        return resolved == null ? link : resolved;
    }

    private static DocumentLink parseDocumentLink(Map<String, Object> link) {
        Map<String, Object> range = MiniJson.asObject(link == null ? null : link.get("range"));
        Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
        Map<String, Object> end = MiniJson.asObject(range == null ? null : range.get("end"));
        Integer startLine = MiniJson.asInt(start == null ? null : start.get("line"));
        Integer startCharacter = MiniJson.asInt(start == null ? null : start.get("character"));
        Integer endLine = MiniJson.asInt(end == null ? null : end.get("line"));
        Integer endCharacter = MiniJson.asInt(end == null ? null : end.get("character"));
        if (startLine == null || startCharacter == null || endLine == null || endCharacter == null || startLine < 0 || startCharacter < 0
            || endLine < 0 || endCharacter < 0 || endLine < startLine || (endLine.equals(startLine) && endCharacter < startCharacter)) return null;
        return new DocumentLink(startLine, startCharacter, endLine, endCharacter, MiniJson.asString(link.get("target")),
            MiniJson.asString(link.get("tooltip")), link);
    }

    public List<DocumentColor> documentColors(String uri) {
        if (!supports(LspCapability.DOCUMENT_COLORS) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("textDocument/documentColor", Map.of("textDocument", Map.of("uri", uri)), 2500L);
        return parseDocumentColors(response == null ? null : response.get("result"));
    }

    static List<DocumentColor> parseDocumentColors(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        List<DocumentColor> colors = new ArrayList<>();
        for (Object valueItem : values) {
            if (colors.size() >= MAX_DOCUMENT_COLORS) break;
            DocumentColor color = parseDocumentColor(MiniJson.asObject(valueItem));
            if (color != null) colors.add(color);
        }
        return List.copyOf(colors);
    }

    private static DocumentColor parseDocumentColor(Map<String, Object> value) {
        Map<String, Object> range = MiniJson.asObject(value == null ? null : value.get("range"));
        Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
        Map<String, Object> end = MiniJson.asObject(range == null ? null : range.get("end"));
        Map<String, Object> color = MiniJson.asObject(value == null ? null : value.get("color"));
        Integer startLine = MiniJson.asInt(start == null ? null : start.get("line"));
        Integer startCharacter = MiniJson.asInt(start == null ? null : start.get("character"));
        Integer endLine = MiniJson.asInt(end == null ? null : end.get("line"));
        Integer endCharacter = MiniJson.asInt(end == null ? null : end.get("character"));
        Double red = normalizedColorComponent(color == null ? null : color.get("red"));
        Double green = normalizedColorComponent(color == null ? null : color.get("green"));
        Double blue = normalizedColorComponent(color == null ? null : color.get("blue"));
        Double alpha = normalizedColorComponent(color == null ? null : color.get("alpha"));
        if (startLine == null || startCharacter == null || endLine == null || endCharacter == null || startLine < 0 || startCharacter < 0
            || endLine < 0 || endCharacter < 0 || endLine < startLine || (endLine.equals(startLine) && endCharacter < startCharacter)
            || red == null || green == null || blue == null || alpha == null) return null;
        return new DocumentColor(startLine, startCharacter, endLine, endCharacter, red, green, blue, alpha);
    }

    private static Double normalizedColorComponent(Object value) {
        if (!(value instanceof Number number)) return null;
        double component = number.doubleValue();
        return Double.isFinite(component) && component >= 0.0 && component <= 1.0 ? component : null;
    }

    public List<Diagnostic> pullDiagnostics(String uri) {
        if (!supports(LspCapability.PULL_DIAGNOSTICS) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> textDocument = Map.of("uri", uri);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        PullDiagnosticReport previous = pullDiagnosticReports.get(uri);
        if (previous != null) params.put("previousResultId", previous.id());
        Integer expected = diagnosticDocumentVersions.get(uri);
        long requestedAt = System.nanoTime();
        Map<String, Object> response = sendRequest("textDocument/diagnostic", params, 3000L);
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        List<Diagnostic> parsed = pullDiagnosticEntries(result, previous);
        if (parsed == null || !storePullDiagnostics(uri, expected, previous, result, parsed, requestedAt)) return List.of();
        Runnable handler = diagnosticsChangedHandler;
        if (handler != null) handler.run();
        return parsed;
    }

    public Map<String, List<Diagnostic>> workspaceDiagnostics() {
        if (!supports(LspCapability.WORKSPACE_DIAGNOSTICS)) return Map.of();
        Map<String, PullDiagnosticReport> previous = new LinkedHashMap<>();
        List<Map<String, Object>> previousResultIds = new ArrayList<>();
        for (var entry : pullDiagnosticReports.entrySet()) {
            if (previousResultIds.size() >= MAX_WORKSPACE_DIAGNOSTIC_REPORTS) break;
            previous.put(entry.getKey(), entry.getValue());
            previousResultIds.add(Map.of("uri", entry.getKey(), "value", entry.getValue().id()));
        }
        Map<String, Integer> expectedVersions = Map.copyOf(diagnosticDocumentVersions);
        long requestedAt = System.nanoTime();
        Map<String, Object> response = sendRequest("workspace/diagnostic", Map.of("previousResultIds", previousResultIds), 5000L);
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        List<Object> reports = MiniJson.asArray(result == null ? null : result.get("items"));
        if (reports == null) return Map.of();
        Map<String, List<Diagnostic>> changed = new LinkedHashMap<>();
        for (Object reportValue : reports) {
            if (changed.size() >= MAX_WORKSPACE_DIAGNOSTIC_REPORTS) break;
            Map<String, Object> report = MiniJson.asObject(reportValue);
            String uri = MiniJson.asString(report == null ? null : report.get("uri"));
            if (uri == null || uri.isBlank()) continue;
            PullDiagnosticReport prior = previous.get(uri);
            List<Diagnostic> entries = pullDiagnosticEntries(report, prior);
            Integer version = MiniJson.asInt(report.get("version"));
            if (entries != null && storePullDiagnostics(uri, version == null ? expectedVersions.get(uri) : version,
                prior, report, entries, requestedAt)) changed.put(uri, entries);
        }
        Runnable handler = diagnosticsChangedHandler;
        if (!changed.isEmpty() && handler != null) handler.run();
        return Map.copyOf(changed);
    }

    private static List<Diagnostic> pullDiagnosticEntries(Map<String, Object> result, PullDiagnosticReport previous) {
        if (result == null) return null;
        String kind = MiniJson.asString(result.get("kind"));
        if ("unchanged".equals(kind)) return previous == null ? null : previous.entries();
        if (!"full".equals(kind)) return null;
        List<Object> items = MiniJson.asArray(result.get("items"));
        return items == null ? null : parseDiagnostics(items);
    }

    private boolean storePullDiagnostics(String uri, Integer version, PullDiagnosticReport previous,
                                         Map<String, Object> result, List<Diagnostic> entries, long requestedAt) {
        synchronized (diagnostics) {
            if (!java.util.Objects.equals(version, diagnosticDocumentVersions.get(uri))) return false;
            var installed = diagnostics.get(uri);
            if (installed != null && installed.freshnessNanos() > requestedAt) return false;
            // An unchanged response refers to its request's previousResultId.
            if ("unchanged".equals(result.get("kind")) && pullDiagnosticReports.get(uri) != previous) return false;
            diagnostics.put(uri, new DiagnosticReport(version, entries, System.nanoTime(), requestedAt));
            String id = MiniJson.asString(result.get("resultId"));
            if (id == null || id.isBlank()) pullDiagnosticReports.remove(uri);
            else pullDiagnosticReports.put(uri, new PullDiagnosticReport(id, entries));
            return true;
        }
    }

    public List<FoldingRange> foldingRanges(String uri) {
        if (!supports(LspCapability.FOLDING_RANGES) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("textDocument/foldingRange", Map.of("textDocument", Map.of("uri", uri)), 2500L);
        return parseFoldingRanges(response == null ? null : response.get("result"));
    }

    static List<FoldingRange> parseFoldingRanges(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        List<FoldingRange> ranges = new ArrayList<>();
        for (Object valueItem : values) {
            if (ranges.size() >= MAX_FOLDING_RANGES) break;
            Map<String, Object> range = MiniJson.asObject(valueItem);
            Integer startLine = MiniJson.asInt(range == null ? null : range.get("startLine"));
            Integer endLine = MiniJson.asInt(range == null ? null : range.get("endLine"));
            Integer startCharacter = MiniJson.asInt(range == null ? null : range.get("startCharacter"));
            Integer endCharacter = MiniJson.asInt(range == null ? null : range.get("endCharacter"));
            if (startLine == null || endLine == null || startLine < 0 || endLine < startLine
                || (startCharacter != null && startCharacter < 0) || (endCharacter != null && endCharacter < 0)) continue;
            ranges.add(new FoldingRange(startLine, endLine, startCharacter == null ? -1 : startCharacter,
                endCharacter == null ? -1 : endCharacter, MiniJson.asString(range.get("kind"))));
        }
        return List.copyOf(ranges);
    }

    public Location definition(String uri, int line, int character) {
        if (!supports(LspCapability.DEFINITION)) {
            return null;
        }
        return textDocumentLocation("textDocument/definition", uri, line, character);
    }

    public Location typeDefinition(String uri, int line, int character) {
        if (!supports(LspCapability.TYPE_DEFINITION)) return null;
        return textDocumentLocation("textDocument/typeDefinition", uri, line, character);
    }

    public List<Location> implementations(String uri, int line, int character) {
        if (!supports(LspCapability.IMPLEMENTATION)) return List.of();
        return textDocumentLocations("textDocument/implementation", uri, line, character, 2500L);
    }

    public List<DocumentHighlight> documentHighlights(String uri, int line, int character) {
        if (!supports(LspCapability.DOCUMENT_HIGHLIGHTS)) return List.of();
        Map<String, Object> response = sendTextDocumentPositionRequest("textDocument/documentHighlight", uri, line, character, 2000L);
        return response == null ? List.of() : parseDocumentHighlights(response.get("result"));
    }

    public List<HierarchyItem> prepareCallHierarchy(String uri, int line, int character) {
        if (!supports(LspCapability.CALL_HIERARCHY)) return List.of();
        Map<String, Object> response = sendTextDocumentPositionRequest("textDocument/prepareCallHierarchy", uri, line, character, 2500L);
        return parseHierarchyItems(response == null ? null : response.get("result"));
    }

    public List<CallHierarchyCall> incomingCalls(HierarchyItem item) {
        return callHierarchyCalls("callHierarchy/incomingCalls", "from", item);
    }

    public List<CallHierarchyCall> outgoingCalls(HierarchyItem item) {
        return callHierarchyCalls("callHierarchy/outgoingCalls", "to", item);
    }

    public List<HierarchyItem> prepareTypeHierarchy(String uri, int line, int character) {
        if (!supports(LspCapability.TYPE_HIERARCHY)) return List.of();
        Map<String, Object> response = sendTextDocumentPositionRequest("textDocument/prepareTypeHierarchy", uri, line, character, 2500L);
        return parseHierarchyItems(response == null ? null : response.get("result"));
    }

    public List<HierarchyItem> typeSupertypes(HierarchyItem item) {
        return typeHierarchyItems("typeHierarchy/supertypes", item);
    }

    public List<HierarchyItem> typeSubtypes(HierarchyItem item) {
        return typeHierarchyItems("typeHierarchy/subtypes", item);
    }

    private List<CallHierarchyCall> callHierarchyCalls(String method, String field, HierarchyItem item) {
        if (!supports(LspCapability.CALL_HIERARCHY) || item == null) return List.of();
        Map<String, Object> response = sendRequest(method, Map.of("item", item.requestPayload()), 3000L);
        List<Object> values = MiniJson.asArray(response == null ? null : response.get("result"));
        if (values == null) return List.of();
        List<CallHierarchyCall> calls = new ArrayList<>();
        for (Object value : values) {
            Map<String, Object> call = MiniJson.asObject(value);
            HierarchyItem target = parseHierarchyItem(call == null ? null : MiniJson.asObject(call.get(field)));
            if (target != null) calls.add(new CallHierarchyCall(target));
        }
        return calls;
    }

    private List<HierarchyItem> typeHierarchyItems(String method, HierarchyItem item) {
        if (!supports(LspCapability.TYPE_HIERARCHY) || item == null) return List.of();
        Map<String, Object> response = sendRequest(method, Map.of("item", item.requestPayload()), 3000L);
        return parseHierarchyItems(response == null ? null : response.get("result"));
    }

    private Location textDocumentLocation(String method, String uri, int line, int character) {
        List<Location> locations = textDocumentLocations(method, uri, line, character, 2000L);
        return locations.isEmpty() ? null : locations.getFirst();
    }

    private List<Location> textDocumentLocations(String method, String uri, int line, int character, long timeoutMs) {
        Map<String, Object> response = sendTextDocumentPositionRequest(method, uri, line, character, timeoutMs);
        if (response == null) {
            return List.of();
        }
        return parseLocations(response.get("result"));
    }

    public List<Location> references(String uri, int line, int character, boolean includeDeclaration) {
        if (!supports(LspCapability.REFERENCES)) {
            return List.of();
        }
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("line", line);
        position.put("character", character);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("includeDeclaration", includeDeclaration);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        params.put("position", position);
        params.put("context", context);

        Map<String, Object> response = sendRequest("textDocument/references", params, 2500L);
        if (response == null) {
            return List.of();
        }
        return parseLocations(response.get("result"));
    }

    public List<TextEdit> rename(String uri, int line, int character, String newName) {
        if (!supports(LspCapability.RENAME) || newName == null || newName.isBlank()) {
            return List.of();
        }
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("line", line);
        position.put("character", character);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        params.put("position", position);
        params.put("newName", newName);

        Map<String, Object> response = sendRequest("textDocument/rename", params, 3000L);
        if (response == null) {
            return List.of();
        }
        Map<String, Object> result = MiniJson.asObject(response.get("result"));
        if (result == null) {
            return List.of();
        }
        return parseWorkspaceEdits(result);
    }

    public List<TextEdit> formatting(String uri, int tabSize, boolean insertSpaces) {
        try {
            return formattingChecked(uri, tabSize, insertSpaces);
        } catch (IOException ignored) {
            return List.of();
        }
    }

    public List<TextEdit> formattingChecked(String uri, int tabSize, boolean insertSpaces) throws IOException {
        if (!supports(LspCapability.FORMATTING)) return List.of();
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("tabSize", Math.max(1, tabSize));
        options.put("insertSpaces", insertSpaces);
        Map<String, Object> response = sendRequest("textDocument/formatting", Map.of("textDocument", Map.of("uri", uri), "options", options), 3000L);
        if (response == null) throw new IOException("LSP formatting request timed out");
        if (response.get("error") != null) throw new IOException("LSP formatting request failed: " + response.get("error"));
        return parseTextEdits(uri, MiniJson.asArray(response.get("result")), null);
    }

    public List<CodeAction> codeActions(String uri, int line, int character, List<Diagnostic> diagnosticsAtCursor) {
        if (!supports(LspCapability.CODE_ACTION)) {
            return List.of();
        }
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> start = new LinkedHashMap<>();
        start.put("line", line);
        start.put("character", character);
        Map<String, Object> end = new LinkedHashMap<>();
        end.put("line", line);
        end.put("character", character + 1);
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("start", start);
        range.put("end", end);

        List<Map<String, Object>> diagnostics = new ArrayList<>();
        if (diagnosticsAtCursor != null) {
            for (Diagnostic diagnostic : diagnosticsAtCursor) {
                if (diagnostic == null) {
                    continue;
                }
                diagnostics.add(diagnostic.codeActionPayload());
            }
        }

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("diagnostics", diagnostics);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        params.put("range", range);
        params.put("context", context);

        Map<String, Object> response = sendRequest("textDocument/codeAction", params, 12000L);
        if (response == null) {
            return List.of();
        }
        List<Object> result = MiniJson.asArray(response.get("result"));
        if (result == null) {
            return List.of();
        }

        List<CodeAction> actions = new ArrayList<>();
        for (Object item : result) {
            Map<String, Object> actionObject = MiniJson.asObject(item);
            if (actionObject == null) {
                continue;
            }
            String title = MiniJson.asString(actionObject.get("title"));
            if (title == null || title.isBlank()) {
                continue;
            }
            String kind = MiniJson.asString(actionObject.get("kind"));
            boolean preferred = Boolean.TRUE.equals(actionObject.get("isPreferred"));
            List<WorkspaceEditOperation> operations = parseWorkspaceOperations(MiniJson.asObject(actionObject.get("edit")));
            String commandId = "";
            Object commandArguments = null;

            Map<String, Object> nestedCommand = MiniJson.asObject(actionObject.get("command"));
            if (nestedCommand != null) {
                String nestedCommandId = MiniJson.asString(nestedCommand.get("command"));
                if (nestedCommandId != null) {
                    commandId = nestedCommandId;
                    commandArguments = nestedCommand.get("arguments");
                }
            } else {
                String directCommandId = MiniJson.asString(actionObject.get("command"));
                if (directCommandId != null) {
                    commandId = directCommandId;
                    commandArguments = actionObject.get("arguments");
                }
            }

            actions.add(new CodeAction(title, kind, preferred, operations, commandId, commandArguments));
        }
        return actions;
    }

    public boolean executeCommand(String commandId, Object arguments) {
        if (!supports(LspCapability.EXECUTE_COMMAND) || commandId == null || commandId.isBlank()) {
            return false;
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("command", commandId);
        if (arguments == null) {
            params.put("arguments", List.of());
        } else if (arguments instanceof List) {
            params.put("arguments", arguments);
        } else {
            params.put("arguments", List.of(arguments));
        }
        Map<String, Object> response = sendRequest("workspace/executeCommand", params, 4000L);
        return response != null && response.get("error") == null;
    }

    List<Diagnostic> cachedDiagnostics(String uri, int maximum) {
        if(maximum<1||maximum>32)throw new IllegalArgumentException("Diagnostic limit");
        var report = diagnostics.get(uri);
        return report == null ? List.of() : report.entries().subList(0, Math.min(maximum, report.entries().size()));
    }

    public List<Diagnostic> getDiagnostics(String uri) {
        DiagnosticReport report = diagnostics.get(uri);
        return report == null ? List.of() : new ArrayList<>(report.entries());
    }

    DiagnosticReport diagnosticReport(String uri) {
        return diagnostics.get(uri);
    }

    public Map<String, List<Diagnostic>> diagnosticsSnapshot() {
        Map<String, List<Diagnostic>> snapshot = new LinkedHashMap<>();
        for (var entry : diagnostics.entrySet()) {
            snapshot.put(entry.getKey(), entry.getValue().entries());
        }
        return Map.copyOf(snapshot);
    }

    public List<NavigationSymbol> documentSymbols(String uri) {
        if (!supports(LspCapability.DOCUMENT_SYMBOLS) || uri == null || uri.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("textDocument/documentSymbol", Map.of("textDocument", Map.of("uri", uri)), 2500L);
        return parseNavigationSymbols(response == null ? null : response.get("result"), uri, true);
    }

    public List<NavigationSymbol> workspaceSymbols(String query) {
        if (!supports(LspCapability.WORKSPACE_SYMBOLS) || query == null || query.isBlank()) return List.of();
        Map<String, Object> response = sendRequest("workspace/symbol", Map.of("query", query), 2500L);
        return parseNavigationSymbols(response == null ? null : response.get("result"), "", false);
    }

    /** Notifications are continuously dispatched by the reader. */
    public void drainNotifications() { }

    public void stop() {
        if (!stopping.compareAndSet(false, true) || closed.get()) return;
        stopTransport();
    }

    private void stopTransport() {
        try {
            sendRequest("shutdown", null, 1000L);
            var written = new CompletableFuture<Void>();
            if (enqueue(() -> {
                try {
                    writeFrame(notification("exit", null));
                    written.complete(null);
                } catch (IOException | RuntimeException failure) {
                    written.completeExceptionally(failure);
                }
            })) written.get(250, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RuntimeException ignored) {
        } finally {
            closeTransport();
        }
        try {
            process.waitFor(250, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void closeTransport() {
        if (!closed.compareAndSet(false, true)) return;
        pendingReplies.forEach((id, request) -> request.response.complete(null));
        writer.shutdownNow();
        serverRequests.shutdownNow();
        // Closing a process pipe can itself wait for a blocked writer.
        Thread.ofVirtual().name("shed-lsp-close").start(process::destroyForcibly);
        var handler = diagnosticsChangedHandler;
        if (handler != null) handler.run();
    }

    private static ThreadPoolExecutor serialExecutor(String name, int capacity) {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(capacity),
            Thread.ofPlatform().daemon().name(name).factory());
    }

    private void initialize(String rootUri, long timeoutMillis) throws IOException {
        Map<String, Object> capabilities = new LinkedHashMap<>();

        Map<String, Object> completionItem = new LinkedHashMap<>();
        completionItem.put("snippetSupport", featureSettings.snippets());
        completionItem.put("commitCharacterSupport", Boolean.TRUE);
        completionItem.put("preselectSupport", Boolean.TRUE);
        completionItem.put("labelDetailsSupport", Boolean.TRUE);
        completionItem.put("documentationFormat", List.of("markdown", "plaintext"));
        completionItem.put("resolveSupport", Map.of("properties", List.of("documentation", "detail", "additionalTextEdits")));
        Map<String, Object> completion = new LinkedHashMap<>();
        completion.put("completionItem", completionItem);
        completion.put("contextSupport", Boolean.TRUE);
        Map<String, Object> hover = new LinkedHashMap<>();
        hover.put("contentFormat", List.of("plaintext"));
        Map<String, Object> semanticTokens = new LinkedHashMap<>();
        semanticTokens.put("requests", Map.of("full", Boolean.TRUE));
        semanticTokens.put("tokenTypes", STANDARD_SEMANTIC_TOKEN_TYPES);
        semanticTokens.put("tokenModifiers", STANDARD_SEMANTIC_TOKEN_MODIFIERS);
        semanticTokens.put("formats", List.of("relative"));
        Map<String, Object> inlayHint = new LinkedHashMap<>();
        inlayHint.put("dynamicRegistration", Boolean.FALSE);
        Map<String, Object> codeLens = new LinkedHashMap<>();
        codeLens.put("dynamicRegistration", Boolean.FALSE);
        Map<String, Object> selectionRange = new LinkedHashMap<>();
        selectionRange.put("dynamicRegistration", Boolean.FALSE);
        Map<String, Object> documentLink = new LinkedHashMap<>();
        documentLink.put("dynamicRegistration", Boolean.FALSE);
        documentLink.put("tooltipSupport", Boolean.TRUE);
        Map<String, Object> colorProvider = new LinkedHashMap<>();
        colorProvider.put("dynamicRegistration", Boolean.FALSE);
        Map<String, Object> diagnostic = new LinkedHashMap<>();
        diagnostic.put("dynamicRegistration", Boolean.FALSE);
        diagnostic.put("relatedDocumentSupport", Boolean.FALSE);
        Map<String, Object> foldingRange = new LinkedHashMap<>();
        foldingRange.put("dynamicRegistration", Boolean.FALSE);
        foldingRange.put("lineFoldingOnly", Boolean.FALSE);
        Map<String, Object> diagnosticsCapability = new LinkedHashMap<>();
        diagnosticsCapability.put("relatedInformation", Boolean.FALSE);
        diagnosticsCapability.put("versionSupport", Boolean.TRUE);
        diagnosticsCapability.put("dataSupport", Boolean.TRUE);
        Map<String, Object> changeAnnotationSupport = new LinkedHashMap<>();
        changeAnnotationSupport.put("groupsOnLabel", Boolean.TRUE);
        Map<String, Object> workspaceEdit = new LinkedHashMap<>();
        workspaceEdit.put("documentChanges", Boolean.TRUE);
        workspaceEdit.put("resourceOperations", List.of("create", "rename", "delete"));
        workspaceEdit.put("changeAnnotationSupport", changeAnnotationSupport);
        Map<String, Object> workspace = new LinkedHashMap<>();
        workspace.put("applyEdit", Boolean.TRUE);
        workspace.put("workspaceEdit", workspaceEdit);
        workspace.put("symbol", Map.of("dynamicRegistration", Boolean.FALSE));

        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("completion", completion);
        textDocument.put("hover", hover);
        textDocument.put("definition", new LinkedHashMap<>());
        textDocument.put("typeDefinition", new LinkedHashMap<>());
        textDocument.put("implementation", new LinkedHashMap<>());
        textDocument.put("documentHighlight", new LinkedHashMap<>());
        textDocument.put("callHierarchy", Map.of("dynamicRegistration", Boolean.FALSE));
        textDocument.put("typeHierarchy", Map.of("dynamicRegistration", Boolean.FALSE));
        textDocument.put("documentSymbol", Map.of("hierarchicalDocumentSymbolSupport", Boolean.TRUE));
        textDocument.put("publishDiagnostics", diagnosticsCapability);
        textDocument.put("codeAction", Map.of("codeActionLiteralSupport", Map.of("codeActionKind",
            Map.of("valueSet", List.of("quickfix", "refactor", "source")))));
        textDocument.put("semanticTokens", semanticTokens);
        textDocument.put("inlayHint", inlayHint);
        textDocument.put("codeLens", codeLens);
        textDocument.put("selectionRange", selectionRange);
        textDocument.put("documentLink", documentLink);
        textDocument.put("colorProvider", colorProvider);
        textDocument.put("diagnostic", diagnostic);
        textDocument.put("foldingRange", foldingRange);
        capabilities.put("textDocument", textDocument);
        capabilities.put("workspace", workspace);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("processId", ProcessHandle.current().pid());
        params.put("rootUri", rootUri);
        params.put("capabilities", capabilities);

        Map<String, Object> response = sendRequest("initialize", params, timeoutMillis);
        if (response == null) {
            throw new IOException("LSP initialize timed out");
        }
        capabilityModel = LspCapabilityModel.fromInitializeResult(response, featureSettings.capabilityEnablement());
        documentSyncKind = parseDocumentSyncKind(response);
        semanticTokenTypes = parseSemanticTokenTypes(response);
        completionTriggerCharacters = parseCompletionTriggerCharacters(response);
        completionResolveSupported = parseCompletionResolveSupport(response);
        codeLensResolveSupported = parseCodeLensResolveSupport(response);
        documentLinkResolveSupported = parseDocumentLinkResolveSupport(response);
        sendNotification("initialized", new LinkedHashMap<>());
        initialized = true;
    }

    static DocumentSyncKind parseDocumentSyncKind(Map<String, Object> response) {
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        Map<String, Object> capabilities = MiniJson.asObject(result == null ? null : result.get("capabilities"));
        Object value = capabilities == null ? null : capabilities.get("textDocumentSync");
        Integer kind = MiniJson.asInt(value);
        if (kind == null) {
            Map<String, Object> options = MiniJson.asObject(value);
            kind = MiniJson.asInt(options == null ? null : options.get("change"));
        }
        return switch (kind == null ? 1 : kind) {
            case 0 -> DocumentSyncKind.NONE;
            case 2 -> DocumentSyncKind.INCREMENTAL;
            default -> DocumentSyncKind.FULL;
        };
    }

    static List<String> parseSemanticTokenTypes(Map<String, Object> response) {
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        Map<String, Object> capabilities = MiniJson.asObject(result == null ? null : result.get("capabilities"));
        Map<String, Object> provider = MiniJson.asObject(capabilities == null ? null : capabilities.get("semanticTokensProvider"));
        Map<String, Object> legend = MiniJson.asObject(provider == null ? null : provider.get("legend"));
        List<Object> tokenTypes = MiniJson.asArray(legend == null ? null : legend.get("tokenTypes"));
        if (tokenTypes == null || tokenTypes.isEmpty()) {
            return List.of();
        }
        List<String> parsed = new ArrayList<>();
        for (Object tokenType : tokenTypes) {
            String value = MiniJson.asString(tokenType);
            parsed.add(value == null ? "" : value);
        }
        return List.copyOf(parsed);
    }

    static Set<String> parseCompletionTriggerCharacters(Map<String, Object> response) {
        Map<String, Object> provider = completionProvider(response);
        List<Object> values = MiniJson.asArray(provider == null ? null : provider.get("triggerCharacters"));
        if (values == null || values.isEmpty()) return Set.of();
        Set<String> characters = new LinkedHashSet<>();
        for (Object value : values) {
            String character = MiniJson.asString(value);
            if (character != null && !character.isEmpty()) characters.add(character);
        }
        return Set.copyOf(characters);
    }

    static boolean parseCodeLensResolveSupport(Map<String, Object> response) {
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        Map<String, Object> capabilities = MiniJson.asObject(result == null ? null : result.get("capabilities"));
        Map<String, Object> provider = MiniJson.asObject(capabilities == null ? null : capabilities.get("codeLensProvider"));
        return Boolean.TRUE.equals(provider == null ? null : provider.get("resolveProvider"));
    }

    static boolean parseDocumentLinkResolveSupport(Map<String, Object> response) {
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        Map<String, Object> capabilities = MiniJson.asObject(result == null ? null : result.get("capabilities"));
        Map<String, Object> provider = MiniJson.asObject(capabilities == null ? null : capabilities.get("documentLinkProvider"));
        return Boolean.TRUE.equals(provider == null ? null : provider.get("resolveProvider"));
    }

    static boolean parseCompletionResolveSupport(Map<String, Object> response) {
        Map<String, Object> provider = completionProvider(response);
        return Boolean.TRUE.equals(provider == null ? null : provider.get("resolveProvider"));
    }

    private static Map<String, Object> completionProvider(Map<String, Object> response) {
        Map<String, Object> result = MiniJson.asObject(response == null ? null : response.get("result"));
        Map<String, Object> capabilities = MiniJson.asObject(result == null ? null : result.get("capabilities"));
        return MiniJson.asObject(capabilities == null ? null : capabilities.get("completionProvider"));
    }

    static List<NavigationSymbol> parseNavigationSymbols(Object result, String defaultUri, boolean hierarchical) {
        List<Object> values = MiniJson.asArray(result);
        if (values == null || values.isEmpty()) return List.of();
        List<NavigationSymbol> symbols = new ArrayList<>();
        for (Object value : values) {
            Map<String, Object> symbol = MiniJson.asObject(value);
            if (symbol == null) continue;
            if (hierarchical && symbol.containsKey("selectionRange")) {
                appendDocumentSymbol(symbols, symbol, defaultUri, 1);
            } else {
                NavigationSymbol parsed = parseFlatSymbol(symbol, defaultUri);
                if (parsed != null) symbols.add(parsed);
            }
        }
        return List.copyOf(symbols);
    }

    private static void appendDocumentSymbol(List<NavigationSymbol> symbols, Map<String, Object> symbol, String uri, int level) {
        String name = MiniJson.asString(symbol.get("name"));
        if (name == null || name.isBlank()) return;
        Map<String, Object> selectionRange = MiniJson.asObject(symbol.get("selectionRange"));
        Map<String, Object> start = MiniJson.asObject(selectionRange == null ? null : selectionRange.get("start"));
        int line = intValue(start == null ? null : start.get("line"));
        int character = intValue(start == null ? null : start.get("character"));
        String detail = MiniJson.asString(symbol.get("detail"));
        symbols.add(new NavigationSymbol(name, detail, intValue(symbol.get("kind")), uri, line, character, level));
        List<Object> children = MiniJson.asArray(symbol.get("children"));
        if (children == null) return;
        for (Object child : children) {
            Map<String, Object> childSymbol = MiniJson.asObject(child);
            if (childSymbol != null) appendDocumentSymbol(symbols, childSymbol, uri, level + 1);
        }
    }

    private static NavigationSymbol parseFlatSymbol(Map<String, Object> symbol, String defaultUri) {
        String name = MiniJson.asString(symbol.get("name"));
        if (name == null || name.isBlank()) return null;
        String detail = MiniJson.asString(symbol.get("containerName"));
        if (detail == null) detail = MiniJson.asString(symbol.get("detail"));
        Map<String, Object> location = MiniJson.asObject(symbol.get("location"));
        String uri = MiniJson.asString(location == null ? null : location.get("uri"));
        if (uri == null || uri.isBlank()) uri = defaultUri;
        Map<String, Object> range = MiniJson.asObject(location == null ? null : location.get("range"));
        Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
        return new NavigationSymbol(name, detail, intValue(symbol.get("kind")), uri,
            intValue(start == null ? null : start.get("line")), intValue(start == null ? null : start.get("character")), 1);
    }

    private static int intValue(Object value) {
        Integer parsed = MiniJson.asInt(value);
        return parsed == null ? 0 : Math.max(0, parsed);
    }

    private Map<String, Object> sendTextDocumentPositionRequest(String method, String uri, int line, int character, long timeoutMs) {
        Map<String, Object> textDocument = new LinkedHashMap<>();
        textDocument.put("uri", uri);
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("line", line);
        position.put("character", character);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("textDocument", textDocument);
        params.put("position", position);
        return sendRequest(method, params, timeoutMs);
    }

    private Map<String, Object> sendRequest(String method, Object params, long timeoutMs) {
        return sendRequest(method, params, timeoutMs, null);
    }

    private Map<String, Object> sendRequest(String method, Object params, long timeoutMs,
                                            java.util.function.BiConsumer<Long, Long> timing) {
        if (closed.get() || Thread.currentThread().isInterrupted() || !requestSlots.tryAcquire()) return null;
        int id = requestIds.incrementAndGet();
        var pending = new PendingRequest();
        pendingReplies.put(id, pending);
        try {
            Map<String, Object> request = notification(method, params);
            request.put("id", id);
            long queued = System.nanoTime();
            if (!enqueue(() -> writeRequest(pending, request))) return null;
            Map<String, Object> response = pending.response.get(timeoutMs, TimeUnit.MILLISECONDS);
            if (response != null && timing != null) {
                timing.accept(pending.started - queued, System.nanoTime() - pending.started);
            }
            return response;
        } catch (TimeoutException | InterruptedException cancelled) {
            if (pending.cancel()) sendNotification("$/cancelRequest", Map.of("id", id));
            if (cancelled instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException error) {
            if (error.getCause() instanceof RuntimeException failure) throw failure;
            return null;
        } finally {
            pendingReplies.remove(id, pending);
            requestSlots.release();
        }
    }

    private static final class PendingRequest {
        private final CompletableFuture<Map<String, Object>> response = new CompletableFuture<>();
        private volatile long started;
        private boolean cancelled;

        synchronized boolean begin() {
            if (cancelled) return false;
            started = System.nanoTime();
            return true;
        }

        synchronized boolean cancel() {
            cancelled = true;
            return started != 0;
        }
    }

    private void writeRequest(PendingRequest pending, Map<String, Object> request) {
        if (!pending.begin()) return;
        try {
            writeFrame(request);
        } catch (IOException error) {
            closeTransport();
        } catch (RuntimeException error) {
            pending.response.completeExceptionally(error);
        }
    }

    private static Map<String, Object> notification(String method, Object params) {
        Map<String, Object> notification = new LinkedHashMap<>();
        notification.put("jsonrpc", "2.0");
        notification.put("method", method);
        notification.put("params", params);
        return notification;
    }

    private void sendNotification(String method, Object params) {
        writeMessage(notification(method, params));
    }

    private boolean enqueue(Runnable task) {
        if (closed.get()) return false;
        try {
            writer.execute(task);
            return true;
        } catch (RejectedExecutionException full) {
            // A dropped document notification would desynchronize the server.
            closeTransport();
            return false;
        }
    }

    private void writeMessage(Map<String, Object> body) {
        enqueue(() -> {
            try { writeFrame(body); }
            catch (IOException | RuntimeException error) { closeTransport(); }
        });
    }

    private void writeFrame(Map<String, Object> body) throws IOException {
        byte[] payload = MiniJson.stringify(body).getBytes(StandardCharsets.UTF_8);
        stdin.write(("Content-Length: " + payload.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        stdin.write(payload);
        stdin.flush();
    }

    private void handleNotification(Map<String, Object> message) {
        String method = MiniJson.asString(message.get("method"));
        if (!"textDocument/publishDiagnostics".equals(method)) {
            return;
        }
        Map<String, Object> params = MiniJson.asObject(message.get("params"));
        if (params == null) {
            return;
        }
        String uri = MiniJson.asString(params.get("uri"));
        List<Object> diagnosticObjects = MiniJson.asArray(params.get("diagnostics"));
        if (uri == null || diagnosticObjects == null) {
            return;
        }
        long received = System.nanoTime();
        Integer version = MiniJson.asInt(params.get("version"));
        if (version == null) version = diagnosticDocumentVersions.get(uri);
        List<Diagnostic> parsed = parseDiagnostics(diagnosticObjects);
        if (!storeDiagnosticReport(uri, version, parsed, received)) return;
        Runnable handler = diagnosticsChangedHandler;
        if (handler != null) handler.run();
    }

    private boolean storeDiagnosticReport(String uri, Integer version, List<Diagnostic> entries, long received) {
        synchronized (diagnostics) {
            if (!java.util.Objects.equals(version, diagnosticDocumentVersions.get(uri))) return false;
            diagnostics.put(uri, new DiagnosticReport(version, entries, received, received));
            return true;
        }
    }

    static List<Diagnostic> parseDiagnostics(List<Object> diagnosticObjects) {
        if (diagnosticObjects == null || diagnosticObjects.isEmpty()) return List.of();
        List<Diagnostic> parsed = new ArrayList<>();
        for (Object diagnosticObject : diagnosticObjects) {
            Map<String, Object> entry = MiniJson.asObject(diagnosticObject);
            if (entry == null) {
                continue;
            }
            Map<String, Object> range = MiniJson.asObject(entry.get("range"));
            Map<String, Object> start = range == null ? null : MiniJson.asObject(range.get("start"));
            Map<String, Object> end = range == null ? null : MiniJson.asObject(range.get("end"));
            int line = start == null || MiniJson.asInt(start.get("line")) == null ? 0 : MiniJson.asInt(start.get("line"));
            int character = start == null || MiniJson.asInt(start.get("character")) == null ? 0 : MiniJson.asInt(start.get("character"));
            int endLine = end == null || MiniJson.asInt(end.get("line")) == null ? line : MiniJson.asInt(end.get("line"));
            int endCharacter = end == null || MiniJson.asInt(end.get("character")) == null ? character + 1 : MiniJson.asInt(end.get("character"));
            int severity = MiniJson.asInt(entry.get("severity")) == null ? 0 : MiniJson.asInt(entry.get("severity"));
            String messageText = MiniJson.asString(entry.get("message"));
            var context = new LinkedHashMap<String, Object>();
            for (String key : List.of("code", "source", "data")) {
                Object value = entry.get(key);
                if (value != null) context.put(key, value);
            }
            parsed.add(new Diagnostic(line, character, endLine, endCharacter, severity, messageText == null ? "" : messageText,
                Map.copyOf(context)));
        }
        return List.copyOf(parsed);
    }

    private void dispatchServerRequest(Map<String, Object> message) {
        try {
            serverRequests.execute(() -> {
                try { handleServerRequest(message); }
                catch (RuntimeException failure) { sendErrorResponse(message.get("id"), -32603, "Server request failed"); }
            });
        } catch (RejectedExecutionException full) {
            sendErrorResponse(message.get("id"), -32603, "Server request queue unavailable");
        }
    }

    private void handleServerRequest(Map<String, Object> message) {
        Object id = message.get("id");
        String method = MiniJson.asString(message.get("method"));
        if ("workspace/applyEdit".equals(method)) {
            handleWorkspaceApplyEditRequest(id, MiniJson.asObject(message.get("params")));
            return;
        }
        sendErrorResponse(id, -32601, "Method not found");
    }

    private void handleWorkspaceApplyEditRequest(Object id, Map<String, Object> params) {
        String label = params == null ? null : MiniJson.asString(params.get("label"));
        Map<String, Object> edit = params == null ? null : MiniJson.asObject(params.get("edit"));
        List<WorkspaceEditOperation> operations = parseWorkspaceOperations(edit);
        WorkspaceEditResponse applied = workspaceEditHandler == null
            ? new WorkspaceEditResponse(false, "workspace/applyEdit handler unavailable")
            : workspaceEditHandler.applyWorkspaceEdit(label, operations);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", applied != null && applied.isApplied());
        if (applied != null && !applied.isApplied() && !applied.getFailureReason().isBlank()) {
            result.put("failureReason", applied.getFailureReason());
        }
        sendResponse(id, result);
    }

    private void sendResponse(Object id, Object result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("result", result);
        writeMessage(response);
    }

    private void sendErrorResponse(Object id, int code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message == null ? "" : message);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("error", error);
        writeMessage(response);
    }

    static List<Location> parseLocations(Object value) {
        Map<String, Object> single = MiniJson.asObject(value);
        List<Object> candidates = single == null ? MiniJson.asArray(value) : List.of(single);
        if (candidates == null || candidates.isEmpty()) return List.of();
        Map<String, Location> unique = new LinkedHashMap<>();
        for (Object candidate : candidates) {
            Location location = parseLocation(MiniJson.asObject(candidate));
            if (location != null) {
                unique.putIfAbsent(location.getUri() + "\u0000" + location.getLine() + "\u0000" + location.getCharacter(), location);
            }
        }
        return List.copyOf(unique.values());
    }

    static List<DocumentHighlight> parseDocumentHighlights(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null || values.isEmpty()) return List.of();
        Map<String, DocumentHighlight> unique = new LinkedHashMap<>();
        for (Object valueItem : values) {
            Map<String, Object> highlight = MiniJson.asObject(valueItem);
            Map<String, Object> range = MiniJson.asObject(highlight == null ? null : highlight.get("range"));
            Map<String, Object> start = MiniJson.asObject(range == null ? null : range.get("start"));
            Map<String, Object> end = MiniJson.asObject(range == null ? null : range.get("end"));
            Integer startLine = MiniJson.asInt(start == null ? null : start.get("line"));
            Integer startCharacter = MiniJson.asInt(start == null ? null : start.get("character"));
            Integer endLine = MiniJson.asInt(end == null ? null : end.get("line"));
            Integer endCharacter = MiniJson.asInt(end == null ? null : end.get("character"));
            if (startLine == null || startCharacter == null || endLine == null || endCharacter == null
                || startLine < 0 || startCharacter < 0 || endLine < startLine
                || endCharacter < 0 || endLine == startLine && endCharacter <= startCharacter) continue;
            Integer parsedKind = MiniJson.asInt(highlight.get("kind"));
            int kind = parsedKind == null || parsedKind < 1 || parsedKind > 3 ? 0 : parsedKind;
            DocumentHighlight parsed = new DocumentHighlight(startLine, startCharacter, endLine, endCharacter, kind);
            String key = startLine + "\u0000" + startCharacter + "\u0000" + endLine + "\u0000" + endCharacter + "\u0000" + kind;
            unique.putIfAbsent(key, parsed);
            if (unique.size() == 500) break;
        }
        return List.copyOf(unique.values());
    }

    private static Location parseLocation(Map<String, Object> location) {
        if (location == null) return null;
        String uri = MiniJson.asString(location.get("uri"));
        Map<String, Object> range = MiniJson.asObject(location.get("range"));
        if (uri == null) {
            uri = MiniJson.asString(location.get("targetUri"));
            if (range == null) {
                range = MiniJson.asObject(location.get("targetSelectionRange"));
                if (range == null) {
                    range = MiniJson.asObject(location.get("targetRange"));
                }
            }
        }
        Map<String, Object> start = range == null ? null : MiniJson.asObject(range.get("start"));
        if (uri == null || start == null) {
            return null;
        }
        Integer line = MiniJson.asInt(start.get("line"));
        Integer character = MiniJson.asInt(start.get("character"));
        if (line == null || character == null) {
            return null;
        }
        return new Location(uri, line, character);
    }

    static List<HierarchyItem> parseHierarchyItems(Object value) {
        List<Object> values = MiniJson.asArray(value);
        if (values == null) return List.of();
        List<HierarchyItem> items = new ArrayList<>();
        for (Object candidate : values) {
            HierarchyItem item = parseHierarchyItem(MiniJson.asObject(candidate));
            if (item != null) items.add(item);
        }
        return items;
    }

    private static HierarchyItem parseHierarchyItem(Map<String, Object> value) {
        if (value == null) return null;
        String name = MiniJson.asString(value.get("name"));
        String uri = MiniJson.asString(value.get("uri"));
        Map<String, Object> selection = MiniJson.asObject(value.get("selectionRange"));
        if (selection == null) selection = MiniJson.asObject(value.get("range"));
        Map<String, Object> start = selection == null ? null : MiniJson.asObject(selection.get("start"));
        Integer line = start == null ? null : MiniJson.asInt(start.get("line"));
        Integer character = start == null ? null : MiniJson.asInt(start.get("character"));
        if (name == null || name.isBlank() || uri == null || line == null || character == null) return null;
        String detail = MiniJson.asString(value.get("detail"));
        Integer kind = MiniJson.asInt(value.get("kind"));
        return new HierarchyItem(name, detail, kind == null ? 0 : kind, uri, line, character, value);
    }

    static List<TextEdit> parseTextEdits(String uri, List<Object> editObjects, Integer documentVersion) {
        if (uri == null || editObjects == null || editObjects.isEmpty()) {
            return List.of();
        }
        List<TextEdit> edits = new ArrayList<>();
        for (Object item : editObjects) {
            Map<String, Object> edit = MiniJson.asObject(item);
            if (edit == null) {
                continue;
            }
            Map<String, Object> range = MiniJson.asObject(edit.get("range"));
            Map<String, Object> start = range == null ? null : MiniJson.asObject(range.get("start"));
            Map<String, Object> end = range == null ? null : MiniJson.asObject(range.get("end"));
            Integer startLine = start == null ? null : MiniJson.asInt(start.get("line"));
            Integer startCharacter = start == null ? null : MiniJson.asInt(start.get("character"));
            Integer endLine = end == null ? null : MiniJson.asInt(end.get("line"));
            Integer endCharacter = end == null ? null : MiniJson.asInt(end.get("character"));
            if (startLine == null || startCharacter == null || endLine == null || endCharacter == null) {
                continue;
            }
            String newText = MiniJson.asString(edit.get("newText"));
            edits.add(new TextEdit(uri, startLine, startCharacter, endLine, endCharacter, newText, documentVersion));
        }
        return edits;
    }

    static List<TextEdit> parseWorkspaceEdits(Map<String, Object> workspaceEdit) {
        List<WorkspaceEditOperation> operations = parseWorkspaceOperations(workspaceEdit);
        List<TextEdit> edits = new ArrayList<>();
        for (WorkspaceEditOperation operation : operations) {
            if (operation != null && operation.getKind() == WorkspaceEditOperation.Kind.TEXT_EDIT && operation.getTextEdit() != null) {
                edits.add(operation.getTextEdit());
            }
        }
        return edits;
    }

    static List<WorkspaceEditOperation> parseWorkspaceOperations(Map<String, Object> workspaceEdit) {
        if (workspaceEdit == null) {
            return List.of();
        }
        List<WorkspaceEditOperation> operations = new ArrayList<>();

        List<Object> documentChanges = MiniJson.asArray(workspaceEdit.get("documentChanges"));
        if (documentChanges != null) {
            for (Object item : documentChanges) {
                Map<String, Object> change = MiniJson.asObject(item);
                if (change == null) {
                    continue;
                }
                String resourceKind = MiniJson.asString(change.get("kind"));
                if (resourceKind != null) {
                    WorkspaceEditOperation operation = parseResourceOperation(resourceKind, change);
                    if (operation != null) {
                        operations.add(operation);
                    }
                    continue;
                }
                Map<String, Object> textDocumentObject = MiniJson.asObject(change.get("textDocument"));
                String changeUri = textDocumentObject == null ? null : MiniJson.asString(textDocumentObject.get("uri"));
                if (changeUri == null) {
                    continue;
                }
                Integer version = MiniJson.asInt(textDocumentObject.get("version"));
                List<Object> editArray = MiniJson.asArray(change.get("edits"));
                if (editArray == null) {
                    continue;
                }
                operations.addAll(textEditOperations(parseTextEdits(changeUri, editArray, version)));
            }
            return operations;
        }

        Map<String, Object> changes = MiniJson.asObject(workspaceEdit.get("changes"));
        if (changes != null) {
            for (Map.Entry<String, Object> entry : changes.entrySet()) {
                List<Object> editArray = MiniJson.asArray(entry.getValue());
                if (editArray == null) {
                    continue;
                }
                operations.addAll(textEditOperations(parseTextEdits(entry.getKey(), editArray, null)));
            }
        }
        return operations;
    }

    private static List<WorkspaceEditOperation> textEditOperations(List<TextEdit> edits) {
        if (edits == null || edits.isEmpty()) {
            return List.of();
        }
        List<WorkspaceEditOperation> operations = new ArrayList<>();
        for (TextEdit edit : edits) {
            if (edit != null) {
                operations.add(WorkspaceEditOperation.textEdit(edit));
            }
        }
        return operations;
    }

    private static WorkspaceEditOperation parseResourceOperation(String kind, Map<String, Object> change) {
        Map<String, Object> options = MiniJson.asObject(change.get("options"));
        boolean overwrite = options != null && Boolean.TRUE.equals(options.get("overwrite"));
        boolean ignoreIfExists = options != null && Boolean.TRUE.equals(options.get("ignoreIfExists"));
        boolean recursive = options != null && Boolean.TRUE.equals(options.get("recursive"));
        boolean ignoreIfNotExists = options != null && Boolean.TRUE.equals(options.get("ignoreIfNotExists"));
        switch (kind) {
            case "create":
                return WorkspaceEditOperation.create(MiniJson.asString(change.get("uri")), overwrite, ignoreIfExists);
            case "rename":
                return WorkspaceEditOperation.rename(MiniJson.asString(change.get("oldUri")), MiniJson.asString(change.get("newUri")), overwrite, ignoreIfExists);
            case "delete":
                return WorkspaceEditOperation.delete(MiniJson.asString(change.get("uri")), recursive, ignoreIfNotExists);
            default:
                return null;
        }
    }

    private void startReaderThread() {
        Thread reader = new Thread(() -> {
            try (BufferedInputStream stdout = new BufferedInputStream(process.getInputStream())) {
                while (true) {
                    int contentLength = readContentLength(stdout);
                    if (contentLength < 0) {
                        return;
                    }
                    byte[] body = stdout.readNBytes(contentLength);
                    if (body.length != contentLength) {
                        return;
                    }
                    Object parsed = MiniJson.parse(new String(body, StandardCharsets.UTF_8));
                    Map<String, Object> message = MiniJson.asObject(parsed);
                    if (message == null) continue;
                    if (message.containsKey("method")) {
                        if (message.containsKey("id")) dispatchServerRequest(message);
                        else handleNotification(message);
                    } else {
                        Integer id = MiniJson.asInt(message.get("id"));
                        PendingRequest request = id == null ? null : pendingReplies.get(id);
                        if (request != null) request.response.complete(message);
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            } finally {
                closeTransport();
            }
        }, "shed-lsp-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private int readContentLength(BufferedInputStream stream) throws IOException {
        StringBuilder headers = new StringBuilder();
        int previous = -1;
        int current;
        while ((current = stream.read()) != -1) {
            headers.append((char) current);
            if (previous == '\r' && current == '\n' && headers.toString().endsWith("\r\n\r\n")) {
                break;
            }
            previous = current;
        }
        if (headers.length() == 0) {
            return -1;
        }
        for (String line : headers.toString().split("\r\n")) {
            if (line.regionMatches(true, 0, "Content-Length:", 0, "Content-Length:".length())) {
                return Integer.parseInt(line.substring("Content-Length:".length()).trim());
            }
        }
        return -1;
    }
}
