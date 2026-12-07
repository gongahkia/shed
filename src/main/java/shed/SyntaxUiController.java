package shed;

import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SyntaxUiController {
    static final int MAX_FULL_SYNTAX_CHARS = 750_000;
    static final int MAX_FULL_SYNTAX_LINES = 20_000;
    private static final int VIRTUAL_SYNTAX_CONTEXT_LINES = 120;
    private static final int SYNTAX_VIEWPORT_MARGIN_LINES = 12;
    private static final int INITIAL_SYNTAX_CONTEXT_LINES = 32;
    private static final int SYNTAX_WARM_IDLE_MS = 200;
    private static final int SYNTAX_WARM_PAUSE_MS = 25;
    private static final int SYNTAX_WARM_SLICE_LINES = 4096;
    private static final long SYNTAX_WARM_SLICE_NANOS = 12_000_000;
    private static final int SYNTAX_EDIT_COALESCE_MS = 32;
    private static final int EDIT_IDLE_DEBOUNCE_MS = 120;
    private static final int LARGE_SYMBOL_IDLE_DEBOUNCE_MS = 1_200;
    private static final int GIT_BLAME_DEBOUNCE_MS = 90;
    private static final int GIT_BLAME_CACHE_LIMIT = 256;
    private final Texteditor editor;
    private int highlightedLine = -1;
    private Timer syntaxHighlightTimer;
    private Timer syntaxWarmTimer;
    private Timer symbolRefreshTimer;
    private Timer gitBlameTimer;
    private FileBuffer cachedSymbolBuffer;
    private VersionedTextSnapshot cachedSymbolText;
    private List<SymbolService.Symbol> cachedSymbols = List.of();
    private int syntaxJobId = -1;
    private volatile long syntaxGeneration;
    private SyntaxRequest pendingSyntax;
    private boolean syntaxShutdown;
    private static final int MAX_LEXICAL_CACHES = 8;
    private final Map<FileBuffer, GrammarHighlightService.LexicalCache> lexicalCaches = new WeakHashMap<>();
    private SyntaxRequest runningSyntax;
    private SyntaxRequest installedSyntax;
    private VersionedTextSnapshot paintedSyntaxText;
    private JTextArea paintedSyntaxArea;
    private int validSyntaxSpanCount;
    private int symbolJobId = -1;
    private long symbolGeneration;
    private FileBuffer pendingSymbolBuffer;
    private VersionedTextSnapshot pendingSymbolText;
    private FileBuffer runningSymbolBuffer;
    private VersionedTextSnapshot runningSymbolText;
    private int bracketJobId = -1;
    private long bracketGeneration;
    private boolean bracketRefreshQueued;
    private final Highlighter.HighlightPainter trailingWhitespacePainter = new DefaultHighlighter.DefaultHighlightPainter(new Color(0x80FF4444, true));
    private final Map<GitBlameKey, String> gitBlameCache = new LinkedHashMap<>(GIT_BLAME_CACHE_LIMIT, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<GitBlameKey, String> eldest) {
            return size() > GIT_BLAME_CACHE_LIMIT;
        }
    };
    private GitBlameKey pendingGitBlame;
    private int gitBlameJobId = -1;

    SyntaxUiController(Texteditor editor) {
        this.editor = editor;
    }

    void updateCurrentLineHighlight() {
        Highlighter highlighter = editor.writingArea.getHighlighter();
        if (!editor.configManager.getShowCurrentLine() || editor.editorState.mode == EditorMode.VISUAL || editor.editorState.mode == EditorMode.VISUAL_LINE) {
            invalidateCurrentLineHighlight();
            return;
        }

        try {
            int caret = editor.writingArea.getCaretPosition();
            int line = editor.writingArea.getLineOfOffset(caret);
            if (editor.currentLineHighlightTag != null && highlightedLine == line) {
                return;
            }
            invalidateCurrentLineHighlight();
            int start = editor.writingArea.getLineStartOffset(line);
            int end = editor.writingArea.getLineEndOffset(line);
            editor.currentLineHighlightTag = highlighter.addHighlight(start, end, editor.currentLinePainter);
            highlightedLine = line;
        } catch (BadLocationException ignored) {
        }
    }

    void invalidateCurrentLineHighlight() {
        Highlighter highlighter = editor.writingArea.getHighlighter();
        if (editor.currentLineHighlightTag != null) {
            highlighter.removeHighlight(editor.currentLineHighlightTag);
            editor.currentLineHighlightTag = null;
        }
        highlightedLine = -1;
    }


    String getGitBlameForCurrentLine(FileBuffer buffer) {
        GitBlameKey key = gitBlameKey(buffer);
        if (key == null) {
            return null;
        }
        String cached = gitBlameCache.get(key);
        if (cached != null) {
            return cached;
        }
        requestGitBlame(key);
        return null;
    }

    void invalidateGitBlame(FileBuffer buffer) {
        if (buffer == null || buffer.getFile() == null) {
            return;
        }
        String path = buffer.getFile().toPath().toAbsolutePath().normalize().toString();
        gitBlameCache.keySet().removeIf(key -> key.path().equals(path));
        if (pendingGitBlame != null && pendingGitBlame.path().equals(path)) {
            pendingGitBlame = null;
        }
    }

    void clearGitBlameCache() {
        gitBlameCache.clear();
        pendingGitBlame = null;
        if (gitBlameJobId >= 0) {
            editor.asyncJobService.cancel(gitBlameJobId);
            gitBlameJobId = -1;
        }
    }

    void shutdown() {
        syntaxShutdown = true;
        syntaxGeneration++;
        pendingSyntax = null;
        lexicalCaches.clear();
        installedSyntax = null;
        paintedSyntaxText = null;
        paintedSyntaxArea = null;
        if (syntaxHighlightTimer != null) syntaxHighlightTimer.stop();
        if (syntaxWarmTimer != null) syntaxWarmTimer.stop();
        if (symbolRefreshTimer != null) symbolRefreshTimer.stop();
        if (gitBlameTimer != null) gitBlameTimer.stop();
        clearGitBlameCache();
        if (syntaxJobId >= 0) editor.asyncJobService.cancel(syntaxJobId);
        if (symbolJobId >= 0) editor.asyncJobService.cancel(symbolJobId);
        if (bracketJobId >= 0) editor.asyncJobService.cancel(bracketJobId);
    }

    private GitBlameKey gitBlameKey(FileBuffer buffer) {
        if (buffer == null || buffer.getFile() == null || buffer.isModified()) {
            return null;
        }
        try {
            int line = editor.writingArea.getLineOfOffset(editor.writingArea.getCaretPosition()) + 1;
            File file = buffer.getFile();
            return new GitBlameKey(file.toPath().toAbsolutePath().normalize().toString(), line, file.lastModified(), file.length(),
                editor.gitBranch == null ? "" : editor.gitBranch);
        } catch (BadLocationException ignored) {
        }
        return null;
    }

    private void requestGitBlame(GitBlameKey key) {
        pendingGitBlame = key;
        if (gitBlameTimer == null) {
            gitBlameTimer = new Timer(GIT_BLAME_DEBOUNCE_MS, event -> startPendingGitBlame());
            gitBlameTimer.setRepeats(false);
        }
        gitBlameTimer.restart();
    }

    private void startPendingGitBlame() {
        if (editor.closingDown) {
            return;
        }
        GitBlameKey key = pendingGitBlame;
        pendingGitBlame = null;
        if (key == null || gitBlameCache.containsKey(key)) {
            return;
        }
        if (gitBlameJobId >= 0) {
            editor.asyncJobService.cancel(gitBlameJobId);
        }
        gitBlameJobId = editor.asyncJobService.submit("Git blame", token -> loadGitBlame(key, token),
            (snapshot, result, error) -> completeGitBlame(key, snapshot, result, error));
    }

    private String loadGitBlame(GitBlameKey key, AsyncJobService.JobToken token) throws Exception {
        long started = System.nanoTime();
        File source = new File(key.path());
        Process process = new ProcessBuilder("git", "blame", "-L", key.line() + "," + key.line(), "--porcelain", source.getName())
            .directory(source.getParentFile()).redirectErrorStream(true).start();
        token.onCancel(process::destroyForcibly);
        try {
            if (!process.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            String author = null;
            String summary = null;
            for (String line : new String(process.getInputStream().readAllBytes()).split("\n")) {
                if (line.startsWith("author ")) author = line.substring(7);
                else if (line.startsWith("summary ")) summary = line.substring(8);
            }
            return author != null && summary != null ? author + ": " + summary : null;
        } finally {
            if (editor.perfService != null) {
                editor.perfService.recordDuration("git.blame", started, "line=" + key.line());
            }
        }
    }

    private void completeGitBlame(GitBlameKey key, AsyncJobService.JobSnapshot snapshot, String result, Exception error) {
        if (snapshot != null && snapshot.getStatus() == AsyncJobService.Status.CANCELLED) {
            return;
        }
        gitBlameJobId = -1;
        if (error == null && result != null) {
            gitBlameCache.put(key, result);
        }
        if (key.equals(gitBlameKey(editor.getCurrentBuffer()))) {
            editor.requestStatusBarRefresh();
        }
    }


    String findCurrentBreadcrumb() {
        publishOutline();
        try {
            FileBuffer buffer = editor.getCurrentBuffer();
            if (buffer == null || cachedSymbolBuffer != buffer || cachedSymbolText != buffer.textSnapshot()) {
                scheduleSymbolRefresh();
                return null;
            }
            int caret = editor.writingArea.getCaretPosition();
            int line = editor.writingArea.getLineOfOffset(caret) + 1;
            if (!cachedSymbols.isEmpty()) {
                List<SymbolService.Symbol> trail = editor.symbolService.breadcrumbTrail(cachedSymbols, line);
                if (!trail.isEmpty()) {
                    StringBuilder breadcrumb = new StringBuilder();
                    for (int i = 0; i < trail.size(); i++) {
                        if (i > 0) {
                            breadcrumb.append(" > ");
                        }
                        breadcrumb.append(trail.get(i).getName());
                    }
                    String value = breadcrumb.toString();
                    if (value.length() > 88) {
                        return "..." + value.substring(value.length() - 85);
                    }
                    return value;
                }
            }
        } catch (BadLocationException ignored) {
        }
        return null;
    }

    void scheduleSyntaxHighlighting() {
        if (syntaxWarmTimer != null) syntaxWarmTimer.stop();
        if (syntaxHighlightTimer == null) {
            syntaxHighlightTimer = new Timer(SYNTAX_EDIT_COALESCE_MS, event -> applySyntaxHighlighting());
            syntaxHighlightTimer.setRepeats(false);
        }
        if (!syntaxHighlightTimer.isRunning()) syntaxHighlightTimer.start();
        scheduleSymbolRefresh();
    }

    void publishOutline() {
        if (editor.outlineDialog == null || !editor.outlineDialog.isShowing()) return;
        var buffer=editor.getCurrentBuffer();var text=buffer==null?null:buffer.textSnapshot();
        editor.outlineDialog.update(buffer,text,buffer==cachedSymbolBuffer&&text==cachedSymbolText?cachedSymbols:List.of());
    }

    String declarationKindAt(FileBuffer buffer, int offset) {
        var text = buffer.textSnapshot();
        if (buffer != cachedSymbolBuffer || text != cachedSymbolText) return "";
        var position = text.positionAt(offset);
        int start = offset;
        int end = offset;
        int lineStart = text.lineStartOffset(position.line());
        int lineEnd = text.lineEndOffset(position.line());
        while (start > lineStart && Character.isJavaIdentifierPart(text.charAt(start - 1))) start--;
        while (end < lineEnd && Character.isJavaIdentifierPart(text.charAt(end))) end++;
        if (start == end) return "";
        String name = text.substring(start, end - start);
        for (var symbol : cachedSymbols) {
            if (symbol.getLine() == position.line() + 1 && symbol.getName().equals(name)) return symbol.getKind();
        }
        return "";
    }

    void scheduleSymbolRefresh() {
        publishOutline();
        FileBuffer buffer = editor.getCurrentBuffer();
        VersionedTextSnapshot text = buffer == null ? null : buffer.textSnapshot();
        if (buffer == cachedSymbolBuffer && text == cachedSymbolText) return;
        if (symbolJobId >= 0 && buffer == runningSymbolBuffer && text == runningSymbolText) return;
        if (symbolRefreshTimer != null && symbolRefreshTimer.isRunning()
            && buffer == pendingSymbolBuffer && text == pendingSymbolText) return;
        pendingSymbolBuffer = buffer;
        pendingSymbolText = text;
        if (symbolRefreshTimer == null) {
            symbolRefreshTimer = new Timer(EDIT_IDLE_DEBOUNCE_MS, event -> refreshSymbolCache());
            symbolRefreshTimer.setRepeats(false);
        }
        symbolRefreshTimer.setInitialDelay(text != null && text.length() > MAX_FULL_SYNTAX_CHARS
            ? LARGE_SYMBOL_IDLE_DEBOUNCE_MS : EDIT_IDLE_DEBOUNCE_MS);
        symbolRefreshTimer.restart();
    }

    private void refreshSymbolCache() {
        pendingSymbolBuffer = null;
        pendingSymbolText = null;
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null) {
            cachedSymbolBuffer = null;
            cachedSymbolText = null;
            cachedSymbols = List.of();
            editor.requestStatusBarRefresh();
            return;
        }
        if (buffer.isLargeFile()) {
            cachedSymbolBuffer = buffer;
            cachedSymbolText = buffer.textSnapshot();
            cachedSymbols = List.of();
            editor.requestStatusBarRefresh();
            return;
        }
        VersionedTextSnapshot text = buffer.textSnapshot();
        if (buffer == cachedSymbolBuffer && text == cachedSymbolText) return;
        if (symbolJobId >= 0 && buffer == runningSymbolBuffer && text == runningSymbolText) return;
        SymbolRequest request = new SymbolRequest(buffer, text, buffer.getFileType(), ++symbolGeneration);
        if (symbolJobId >= 0) editor.asyncJobService.cancel(symbolJobId);
        runningSymbolBuffer = buffer;
        runningSymbolText = text;
        symbolJobId = editor.asyncJobService.submit("Symbol cache", token -> {
            long started = System.nanoTime();
            List<SymbolService.Symbol> symbols = List.copyOf(editor.symbolService.collectSymbols(
                request.text().text(), request.fileType(), token::isCancelled));
            if (editor.perfService != null) {
                editor.perfService.recordDuration("symbol.cache", started,
                    "chars=" + request.text().length() + " lines=" + request.text().lineCount());
            }
            return new SymbolResult(request, symbols);
        }, (snapshot, result, error) -> applySymbolCache(snapshot, result, error));
    }

    private void applySymbolCache(AsyncJobService.JobSnapshot job, SymbolResult result, Exception error) {
        if (job != null && job.getId() == symbolJobId) {
            symbolJobId = -1;
            runningSymbolBuffer = null;
            runningSymbolText = null;
        }
        if (job == null || job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null || error != null) return;
        SymbolRequest request = result.request();
        if (request.generation() != symbolGeneration || request.buffer() != editor.getCurrentBuffer()
            || request.buffer().textSnapshot() != request.text()) return;
        cachedSymbolBuffer = request.buffer();
        cachedSymbolText = request.text();
        cachedSymbols = result.symbols();
        publishOutline();
        editor.requestStatusBarRefresh();
    }

    private record GitBlameKey(String path, int line, long modifiedAtMillis, long size, String branch) {
    }


    String findCurrentScopeHeuristic() {
        try {
            String text = editor.writingArea.getText();
            int caret = editor.writingArea.getCaretPosition();
            int line = editor.writingArea.getLineOfOffset(caret);
            // Search backward from current line for a function/class/method definition
            for (int i = line; i >= Math.max(0, line - 200); i--) {
                int ls = editor.writingArea.getLineStartOffset(i);
                int le = editor.writingArea.getLineEndOffset(i);
                String lineText = text.substring(ls, le).trim();
                // Match common patterns: function/def/fn/func/class/impl/pub fn/public/private/protected
                if (lineText.matches("^(public|private|protected|static|async|export|default)?\\s*(class|interface|enum|struct|impl|trait)\\s+\\w+.*")
                        || lineText.matches("^(public|private|protected|static|abstract|final)?\\s*(\\w+\\s+)*\\w+\\s*\\([^)]*\\).*\\{?\\s*$")
                        || lineText.matches("^(def|fn|func|function|sub|proc|method)\\s+\\w+.*")
                        || lineText.matches("^(pub\\s+)?(fn|async fn)\\s+\\w+.*")
                        || lineText.matches("^(const|let|var)\\s+\\w+\\s*=\\s*(function|\\([^)]*\\)\\s*=>).*")) {
                    // Extract just the name portion
                    String name = lineText.replaceAll("[{(].*", "").replaceAll("\\s*->.*", "").trim();
                    if (name.length() > 50) name = name.substring(0, 50) + "...";
                    return name;
                }
            }
        } catch (BadLocationException ignored) {}
        return null;
    }


    void updateMatchingBracketHighlight() {
        Highlighter highlighter = editor.writingArea.getHighlighter();
        for (Object tag : editor.matchBracketTags) {
            highlighter.removeHighlight(tag);
        }
        editor.matchBracketTags.clear();

        int caret = editor.writingArea.getCaretPosition();
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null) return;
        VersionedTextSnapshot text = buffer.textSnapshot();
        int length = text.length();
        // Swing can notify the caret before the buffer's document listener updates its
        // immutable snapshot. Never index that older snapshot with the new caret offset.
        if (length != editor.writingArea.getDocument().getLength()) {
            if (!bracketRefreshQueued) {
                bracketRefreshQueued = true;
                javax.swing.SwingUtilities.invokeLater(() -> {
                    bracketRefreshQueued = false;
                    if (buffer == editor.getCurrentBuffer() && buffer.textSnapshot().length() == editor.writingArea.getDocument().getLength())
                        updateMatchingBracketHighlight();
                });
            }
            return;
        }
        if (length == 0) return;

        // Check char at caret and before caret
        int bracketPos = -1;
        if (caret < length && isBracketChar(text.charAt(caret))) {
            bracketPos = caret;
        } else if (caret > 0 && isBracketChar(text.charAt(caret - 1))) {
            bracketPos = caret - 1;
        }
        if (bracketPos < 0) return;

        char bracket = text.charAt(bracketPos);
        if (length <= MAX_FULL_SYNTAX_CHARS) {
            addMatchingBracketHighlights(highlighter, bracketPos, findMatchingBracketPos(text.text(), bracketPos, bracket));
            return;
        }
        BracketRequest request = new BracketRequest(buffer, text, caret, bracketPos, bracket, ++bracketGeneration);
        if (bracketJobId >= 0) editor.asyncJobService.cancel(bracketJobId);
        bracketJobId = editor.asyncJobService.submit("Bracket match", token -> {
            int match = findMatchingBracketPos(request.text().text(), request.bracketPosition(), request.bracket());
            return new BracketResult(request, match);
        }, (snapshot, result, error) -> applyBracketMatch(snapshot, result, error));
    }

    private void applyBracketMatch(AsyncJobService.JobSnapshot job, BracketResult result, Exception error) {
        if (job == null || job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null || error != null) return;
        bracketJobId = -1;
        BracketRequest request = result.request();
        if (request.generation() != bracketGeneration || request.buffer() != editor.getCurrentBuffer()
            || request.buffer().textSnapshot() != request.text() || editor.writingArea.getCaretPosition() != request.caret()) return;
        addMatchingBracketHighlights(editor.writingArea.getHighlighter(), request.bracketPosition(), result.matchPosition());
    }

    private void addMatchingBracketHighlights(Highlighter highlighter, int bracketPosition, int matchPosition) {
        if (matchPosition < 0) return;
        try {
            Highlighter.HighlightPainter matchPainter = new DefaultHighlighter.DefaultHighlightPainter(new Color(0x44FFFFFF, true));
            editor.matchBracketTags.add(highlighter.addHighlight(bracketPosition, bracketPosition + 1, matchPainter));
            editor.matchBracketTags.add(highlighter.addHighlight(matchPosition, matchPosition + 1, matchPainter));
        } catch (BadLocationException ignored) {
        }
    }


    boolean isBracketChar(char c) {
        return c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}';
    }


    int findMatchingBracketPos(String text, int pos, char bracket) {
        char match;
        int direction;
        switch (bracket) {
            case '(': match = ')'; direction = 1; break;
            case ')': match = '('; direction = -1; break;
            case '[': match = ']'; direction = 1; break;
            case ']': match = '['; direction = -1; break;
            case '{': match = '}'; direction = 1; break;
            case '}': match = '{'; direction = -1; break;
            default: return -1;
        }
        int depth = 0;
        for (int i = pos; i >= 0 && i < text.length(); i += direction) {
            char c = text.charAt(i);
            if (c == bracket) depth++;
            else if (c == match) depth--;
            if (depth == 0) return i;
        }
        return -1;
    }


    void refreshLineNumberPanel() {
        for (EditorPane pane : editor.editorPanes) {
            pane.getLineNumberPanel().setMode(editor.lineNumberMode);
            pane.getLineNumberPanel().setHighlightCurrentLine(editor.configManager.getShowCurrentLine());
            pane.getLineNumberPanel().setColors(
                editor.configManager.getLineNumberBackground(),
                editor.configManager.getLineNumberForeground(),
                editor.configManager.getLineNumberActiveForeground()
            );
            if (editor.goyoModeEnabled || editor.lineNumberMode == LineNumberMode.NONE) {
                pane.getScrollPane().setRowHeaderView(null);
            } else {
                pane.getScrollPane().setRowHeaderView(pane.getLineNumberPanel());
            }
            pane.getLineNumberPanel().repaint();
        }
        if (editor.debugSessionController != null) editor.debugSessionController.refreshBreakpointMarkers();
        editor.editorHostPanel.revalidate();
        editor.editorHostPanel.repaint();
    }


    void applyInitialThemeColors() {
        editor.editorUiController.applyInitialUiTheme();
        applyEditorThemeColors();
    }

    void applyThemeColors() {
        editor.editorUiController.applyUiTheme();
        applyEditorThemeColors();
    }

    private void applyEditorThemeColors() {
        if (editor.toolWindowHost != null) editor.toolWindowHost.refreshAppearance();
        if (editor.inlineFindBar != null) editor.inlineFindBar.refreshAppearance();
        if (editor.openEditorsBar != null) editor.openEditorsBar.refreshAppearance();
        if (editor.workbenchHeader != null) editor.workbenchHeader.refreshAppearance();
        editor.editorUiController.refreshPaneFocus();
        Color editorForeground = editor.configManager.getEditorForeground();
        Color caretColor = editor.configManager.getCaretColor();
        Color selectionColor = editor.configManager.getSelectionColor();
        Color selectionTextColor = editor.configManager.getSelectionTextColor();

        editor.currentLinePainter = new DefaultHighlighter.DefaultHighlightPainter(editor.configManager.getCurrentLineHighlightColor());
        invalidateCurrentLineHighlight();
        editor.substitutePreviewPainter = new DefaultHighlighter.DefaultHighlightPainter(editor.configManager.getSubstitutePreviewColor());
        editor.syntaxKeywordColor = editor.configManager.getSyntaxKeywordColor();
        editor.syntaxStringColor = editor.configManager.getSyntaxStringColor();
        editor.syntaxCommentColor = editor.configManager.getSyntaxCommentColor();
        editor.syntaxNumberColor = editor.configManager.getSyntaxNumberColor();

        editor.statusBar.setBackground(editor.configManager.getStatusBarBackground());
        editor.statusBar.setForeground(editor.configManager.getStatusBarForeground());
        editor.editorUiController.refreshFooterBorder();
        if (editor.positionCue != null) {
            editor.positionCue.setBackground(editor.configManager.getStatusBarBackground());
            editor.positionCue.setForeground(editor.configManager.getStatusBarForeground());
        }
        editor.commandBar.setBackground(editor.configManager.getCommandBarBackground());
        editor.commandBar.setForeground(editor.configManager.getCommandBarForeground());

        if (editor.fileExplorer != null) editor.fileExplorer.refreshAppearance();
        editor.editorUiController.refreshComparisonAppearance();
        for (EditorPane pane : editor.editorPanes) {
            JTextArea area = pane.getTextArea();
            editor.editorUiController.applySourceInsets(area);
            pane.getSearchManager().setHighlightColors(editor.configManager.getSearchHighlightColor(),
                editor.configManager.getCurrentSearchHighlightColor());
            area.setForeground(editorForeground);
            area.setCaretColor(caretColor);
            area.setSelectionColor(selectionColor);
            area.setSelectedTextColor(selectionTextColor);
            if (pane.getAlternateComponent() instanceof FileTreePanel explorer) explorer.refreshAppearance();
            if (pane.getAlternateComponent() instanceof NotebookPanel notebook)
                notebook.refreshAppearance(editor.configManager, editor.resolveEditorFont(), editor.resolveUiFont(),
                    component -> editor.editorUiController.applyUiTheme(component));
        }

        editor.refreshMarkdownPreviews();
        for (PtyTerminalPane terminalPane : editor.ptyTerminalPanes.values()) {
            terminalPane.refreshAppearance(editor.configManager, editor.resolveTerminalFont());
        }
        editor.terminalController.workbench().refreshAppearance();

        if (editor.editorState.mode != null) {
            editor.writingArea.setBackground(editor.getModeBackground(editor.editorState.mode));
        }
        editor.updateZenModeLayout();
        editor.refreshLimelight();

        refreshLineNumberPanel();
        updateCurrentLineHighlight();
        applySyntaxHighlighting();
        updateSubstitutePreview();
        editor.updateStatusBar();
    }


    void applySyntaxHighlighting() {
        if (syntaxShutdown) return;
        FileBuffer buffer = editor.getCurrentBuffer();
        if (!shouldHighlightSyntax(buffer) || buffer.textSnapshot().length() == 0) {
            if (syntaxWarmTimer != null) syntaxWarmTimer.stop();
            syntaxGeneration++;
            pendingSyntax = null;
            clearSyntaxHighlighting();
            editor.writingArea.repaint();
            return;
        }
        VersionedTextSnapshot text = buffer.textSnapshot();
        EnumMap<GrammarHighlightService.Scope, Color> colors = syntaxColors();
        boolean whitespace = editor.configManager.getShowWhitespace();
        boolean virtualized = buffer.getFileType() == FileType.MARKDOWN
            || text.length() > MAX_FULL_SYNTAX_CHARS || text.lineCount() > MAX_FULL_SYNTAX_LINES;
        Range visible = virtualized ? syntaxViewport(text, SYNTAX_VIEWPORT_MARGIN_LINES) : new Range(0, text.length());
        SyntaxRequest latest = pendingSyntax != null ? pendingSyntax
            : runningSyntax != null && runningSyntax.generation() == syntaxGeneration ? runningSyntax : installedSyntax;
        if (coversViewport(latest, buffer, text, visible, colors, whitespace)) return;
        if (syntaxWarmTimer != null) syntaxWarmTimer.stop();
        long generation = ++syntaxGeneration;
        boolean initial = installedSyntax == null || installedSyntax.text() != text;
        Range padded = !virtualized ? visible : initial ? syntaxViewport(text, INITIAL_SYNTAX_CONTEXT_LINES) : syntaxViewport(text);
        GrammarHighlightService.LexicalCache cache = virtualized && buffer.getFileType() != FileType.HTML ? lexicalCache(buffer) : null;
        long cacheGeneration = cache == null ? 0 : cache.bind(text);
        SyntaxRequest request = new SyntaxRequest(buffer, text, buffer.getFileType(), colors,
            whitespace, virtualized, padded.start(), padded.end(), generation,
            buffer.getDocument(), buffer.documentRevision(), cache, cacheGeneration);
        // One queued/running job and one replaceable newest request. Superseded work
        // checks syntaxGeneration cooperatively, without filling the executor with cancelled Futures.
        if (syntaxJobId >= 0) pendingSyntax = request;
        else startSyntaxJob(request);
    }

    private static boolean coversViewport(SyntaxRequest request, FileBuffer buffer, VersionedTextSnapshot text, Range viewport,
                                          Map<GrammarHighlightService.Scope, Color> colors, boolean whitespace) {
        return request != null && request.buffer() == buffer && request.text() == text
            && request.document() == buffer.getDocument() && request.revision() == buffer.documentRevision()
            && request.fileType() == buffer.getFileType() && request.showWhitespace() == whitespace
            && request.colors().equals(colors) && request.visibleStart() <= viewport.start() && request.visibleEnd() >= viewport.end();
    }

    private void startSyntaxJob(SyntaxRequest request) {
        runningSyntax = request;
        syntaxJobId = editor.asyncJobService.submit("Syntax highlighting", token -> highlightSnapshot(request, token),
            (snapshot, result, error) -> applySyntaxSnapshot(snapshot, result, error));
    }

    private void scheduleSyntaxWarm(int delay) {
        if (syntaxWarmTimer == null) {
            syntaxWarmTimer = new Timer(delay, event -> startSyntaxWarm());
            syntaxWarmTimer.setRepeats(false);
        }
        syntaxWarmTimer.setInitialDelay(delay);
        syntaxWarmTimer.restart();
    }

    private void startSyntaxWarm() {
        SyntaxRequest request = installedSyntax;
        if (syntaxShutdown || syntaxJobId >= 0 || request == null || request.lexicalCache() == null
            || request.generation() != syntaxGeneration || request.buffer() != editor.getCurrentBuffer()
            || request.text() != request.buffer().textSnapshot() || paintedSyntaxArea != editor.writingArea) return;
        int last = request.lexicalCache().lastVerifiedLine(request.text(), request.cacheGeneration());
        if (last < 0 || last >= request.text().lineCount() - 1) return;
        // Use the same slot as foreground syntax so only one scan can publish cache state.
        syntaxJobId = editor.asyncJobService.submit("Warm syntax checkpoints", token -> {
            long started = System.nanoTime();
            boolean more = editor.grammarHighlightService.warmCheckpoints(request.text(), request.lexicalCache(),
                request.cacheGeneration(), SYNTAX_WARM_SLICE_LINES, () -> token.isCancelled()
                    || request.generation() != syntaxGeneration || System.nanoTime() - started >= SYNTAX_WARM_SLICE_NANOS);
            editor.perfService.recordDuration("syntax.warm", started, "fromLine=" + last);
            return more;
        }, (job, more, error) -> {
            if (!finishSyntaxJob(job)) return;
            if (!syntaxShutdown && request.generation() == syntaxGeneration && Boolean.TRUE.equals(more)) {
                scheduleSyntaxWarm(SYNTAX_WARM_PAUSE_MS);
            }
        });
    }

    private GrammarHighlightService.LexicalCache lexicalCache(FileBuffer buffer) {
        lexicalCaches.keySet().removeIf(value -> !editor.buffers.contains(value));
        GrammarHighlightService.LexicalCache cache = lexicalCaches.get(buffer);
        if (cache == null || cache.fileType != buffer.getFileType()) {
            if (lexicalCaches.size() >= MAX_LEXICAL_CACHES) lexicalCaches.remove(lexicalCaches.keySet().iterator().next());
            cache = new GrammarHighlightService.LexicalCache(buffer.getFileType());
            lexicalCaches.put(buffer, cache);
        }
        return cache;
    }

    MarkdownKeyboardContext.State markdownKeyboardContext(FileBuffer buffer, int line, int offset) {
        var cache = lexicalCaches.get(buffer);
        if (offset == 0) return MarkdownKeyboardContext.TEXT;
        return cache == null ? MarkdownKeyboardContext.UNKNOWN : cache.keyboardContext(buffer.textSnapshot(), line, offset);
    }

    void lexicalDocumentChanged(FileBuffer buffer, FileBuffer.DocumentTextChange change) {
        GrammarHighlightService.LexicalCache cache = lexicalCaches.get(buffer);
        if (change == null) return;
        if (cache != null) {
            if (change.incremental()) cache.changed(change.before(), change.after(), change.offset(), change.removedLength());
            else cache.bind(change.after());
        }
        if (paintedSyntaxText != change.before() || paintedSyntaxArea != editor.writingArea) return;
        if (!change.incremental() || buffer.getFileType() == FileType.MARKDOWN) {
            clearSyntaxHighlighting();
            return;
        }
        // The grammar state and offsets preceding the edited line still agree.
        int prefixEnd = change.before().lineStartOffset(change.before().positionAt(change.offset()).line());
        int low = 0, high = validSyntaxSpanCount;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (editor.syntaxForegroundSpans.get(middle).end <= prefixEnd) low = middle + 1;
            else high = middle;
        }
        validSyntaxSpanCount = low;
        paintedSyntaxText = change.after();
        clearWhitespaceHighlights();
    }

    void forgetLexicalState(FileBuffer buffer) { lexicalCaches.remove(buffer); }

    private SyntaxResult highlightSnapshot(SyntaxRequest request, AsyncJobService.JobToken token) {
        long started = System.nanoTime();
        java.util.function.BooleanSupplier cancelled = () -> token.isCancelled() || request.generation() != syntaxGeneration;
        if (cancelled.getAsBoolean()) return null;
        List<SyntaxSpan> spans = new ArrayList<>();
        List<GrammarHighlightService.Token> tokens;
        String detail;
        if (request.lexicalCache() != null) {
            GrammarHighlightService.LexicalResult result = editor.grammarHighlightService.highlightCached(request.text(),
                request.visibleStart(), request.visibleEnd(), request.lexicalCache(), request.cacheGeneration(), cancelled);
            if (result == null) return null;
            tokens = result.tokens();
            detail = "scanChars=" + result.scannedCharacters() + " readChars=" + result.readCharacters()
                + " scanStart=" + result.scanStart() + " checkpoints=" + result.checkpoints();
        } else {
            GrammarHighlightService grammar = new GrammarHighlightService();
            int scanEnd = request.virtualized()
                ? request.text().lineEndOffset(request.text().positionAt(request.visibleEnd()).line()) : request.text().length();
            String source = request.text().substring(0, scanEnd);
            tokens = request.virtualized()
                ? grammar.highlightViewport(source, request.fileType(), request.visibleStart(), request.visibleEnd(), cancelled)
                : grammar.highlightSnapshot(source, request.fileType(), cancelled);
            detail = "scanChars=" + source.length();
        }
        if (cancelled.getAsBoolean()) return null;
        for (GrammarHighlightService.Token value : tokens) {
            if (cancelled.getAsBoolean()) return null;
            Color color = request.colors().get(value.scope());
            if (color != null) spans.add(new SyntaxSpan(value.start(), value.end(), color));
        }
        List<Range> trailingWhitespace = request.showWhitespace()
            ? trailingWhitespace(request.text(), request.virtualized() ? request.visibleStart() : 0,
                request.virtualized() ? request.visibleEnd() : request.text().length()) : List.of();
        if (editor.perfService != null) {
            editor.perfService.recordDuration("syntax.highlight", started,
                detail + " totalChars=" + request.text().length() + " tokens=" + tokens.size());
        }
        return new SyntaxResult(request, List.copyOf(spans), trailingWhitespace);
    }

    private boolean finishSyntaxJob(AsyncJobService.JobSnapshot job) {
        if (job == null || job.getId() != syntaxJobId) return false;
        syntaxJobId = -1;
        runningSyntax = null;
        if (!syntaxShutdown && pendingSyntax != null) {
            SyntaxRequest next = pendingSyntax;
            pendingSyntax = null;
            startSyntaxJob(next);
        }
        return true;
    }

    private void applySyntaxSnapshot(AsyncJobService.JobSnapshot job, SyntaxResult result, Exception error) {
        if (!finishSyntaxJob(job)) return;
        if (syntaxShutdown || job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null || error != null) return;
        SyntaxRequest request = result.request();
        if (request.generation() != syntaxGeneration || request.buffer() != editor.getCurrentBuffer()
            || request.buffer().textSnapshot() != request.text() || request.document() != editor.writingArea.getDocument()
            || request.buffer().documentRevision() != request.revision()) return;
        clearSyntaxHighlighting();
        editor.syntaxForegroundSpans.addAll(result.spans());
        installedSyntax = request;
        paintedSyntaxText = request.text();
        paintedSyntaxArea = editor.writingArea;
        validSyntaxSpanCount = result.spans().size();
        Highlighter highlighter = editor.writingArea.getHighlighter();
        for (Range range : result.trailingWhitespace()) {
            try {
                editor.syntaxHighlightTags.add(highlighter.addHighlight(range.start(), range.end(), trailingWhitespacePainter));
            } catch (BadLocationException ignored) {
            }
        }
        editor.applyBracketHighlighting();
        editor.writingArea.repaint();
        if (request.lexicalCache() != null) scheduleSyntaxWarm(SYNTAX_WARM_IDLE_MS);
    }

    List<SyntaxSpan> currentSyntaxSpans(JTextArea area) {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (area == null || area != editor.writingArea || area != paintedSyntaxArea || buffer == null
            || area.getDocument() != buffer.getDocument() || buffer.textSnapshot() != paintedSyntaxText) return List.of();
        return validSyntaxSpanCount == editor.syntaxForegroundSpans.size() ? editor.syntaxForegroundSpans
            : editor.syntaxForegroundSpans.subList(0, validSyntaxSpanCount);
    }

    boolean markdownSyntaxIsCurrent(javax.swing.text.Document document) {
        FileBuffer buffer = editor.getCurrentBuffer();
        return buffer == null || buffer.getFileType() != FileType.MARKDOWN
            || installedSyntax != null && installedSyntax.text() == buffer.textSnapshot()
            && installedSyntax.document() == document && installedSyntax.revision() == buffer.documentRevision();
    }

    private EnumMap<GrammarHighlightService.Scope, Color> syntaxColors() {
        EnumMap<GrammarHighlightService.Scope, Color> colors = new EnumMap<>(GrammarHighlightService.Scope.class);
        for (GrammarHighlightService.Scope scope : GrammarHighlightService.Scope.values()) {
            Color color = colorFor(scope);
            if (color != null) colors.put(scope, color);
        }
        return colors;
    }

    private Range syntaxViewport(VersionedTextSnapshot text) {
        return syntaxViewport(text, VIRTUAL_SYNTAX_CONTEXT_LINES);
    }

    private Range syntaxViewport(VersionedTextSnapshot text, int padding) {
        try {
            Rectangle visible = editor.writingArea.getVisibleRect();
            int start = editor.writingArea.viewToModel2D(new Point(visible.x, visible.y));
            int end = editor.writingArea.viewToModel2D(new Point(visible.x + visible.width, visible.y + visible.height));
            int startLine = Math.max(0, text.positionAt(Math.max(0, start)).line() - padding);
            int endLine = Math.min(text.lineCount() - 1, text.positionAt(Math.max(0, end)).line() + padding);
            return new Range(text.lineStartOffset(startLine), text.lineEndOffset(endLine));
        } catch (RuntimeException ignored) {
            return new Range(0, text.length());
        }
    }

    static boolean shouldHighlightSyntax(FileBuffer buffer) {
        return buffer != null && !buffer.isLargeFile() && buffer.isSyntaxHighlightingEnabled();
    }

    private List<Range> trailingWhitespace(VersionedTextSnapshot text, int visibleStart, int visibleEnd) {
        List<Range> ranges = new ArrayList<>();
        int firstLine = text.positionAt(Math.max(0, visibleStart)).line();
        int lastLine = text.positionAt(Math.max(0, visibleEnd)).line();
        for (int line = firstLine; line <= lastLine; line++) {
            int start = text.lineStartOffset(line);
            int end = text.lineEndOffset(line);
            int trailing = end;
            while (trailing > start && Character.isWhitespace(text.charAt(trailing - 1))) trailing--;
            if (trailing < end) ranges.add(new Range(trailing, end));
        }
        return List.copyOf(ranges);
    }

    private Color colorFor(GrammarHighlightService.Scope scope) {
        return switch (scope) {
            case KEYWORD -> editor.syntaxKeywordColor;
            case STRING -> editor.syntaxStringColor;
            case COMMENT -> editor.syntaxCommentColor;
            case NUMBER -> editor.syntaxNumberColor;
            case TYPE -> editor.configManager.getSyntaxTypeColor();
            case FUNCTION -> editor.configManager.getSyntaxFunctionColor();
            case CONSTANT -> editor.configManager.getSyntaxConstantColor();
            case ANNOTATION -> editor.configManager.getSyntaxAnnotationColor();
        };
    }


    static boolean shouldSkipSyntaxHighlighting(int charCount, int lineCount, boolean largeFile) {
        return largeFile;
    }

    private record SyntaxRequest(FileBuffer buffer, VersionedTextSnapshot text, FileType fileType,
                                 EnumMap<GrammarHighlightService.Scope, Color> colors, boolean showWhitespace,
                                 boolean virtualized, int visibleStart, int visibleEnd, long generation,
                                 javax.swing.text.Document document, long revision,
                                 GrammarHighlightService.LexicalCache lexicalCache, long cacheGeneration) { }
    private record SyntaxResult(SyntaxRequest request, List<SyntaxSpan> spans, List<Range> trailingWhitespace) { }
    private record SymbolRequest(FileBuffer buffer, VersionedTextSnapshot text, FileType fileType, long generation) { }
    private record SymbolResult(SymbolRequest request, List<SymbolService.Symbol> symbols) { }
    private record BracketRequest(FileBuffer buffer, VersionedTextSnapshot text, int caret, int bracketPosition, char bracket, long generation) { }
    private record BracketResult(BracketRequest request, int matchPosition) { }
    private record Range(int start, int end) { }


    void clearSyntaxHighlighting() {
        clearWhitespaceHighlights();
        installedSyntax = null;
        paintedSyntaxText = null;
        paintedSyntaxArea = null;
        validSyntaxSpanCount = 0;
        editor.syntaxForegroundSpans.clear();
        editor.clearBracketHighlighting();
    }

    private void clearWhitespaceHighlights() {
        JTextArea area = paintedSyntaxArea == null ? editor.writingArea : paintedSyntaxArea;
        Highlighter highlighter = area.getHighlighter();
        for (Object tag : editor.syntaxHighlightTags) highlighter.removeHighlight(tag);
        editor.syntaxHighlightTags.clear();
    }

    String[] syntaxKeywordsFor(FileType fileType) {
        return editor.syntaxHighlightService.keywordsFor(fileType);
    }


    void highlightJavaAnnotations(String text, boolean[] masked) {
        int i = 0;
        while (i < text.length()) {
            if (masked[i] || text.charAt(i) != '@') {
                i++;
                continue;
            }
            int start = i;
            int end = i + 1;
            while (end < text.length()) {
                char c = text.charAt(end);
                if (!isIdentifierChar(c) && c != '.') {
                    break;
                }
                end++;
            }
            if (end > start + 1) {
                addSyntaxHighlight(start, end, editor.syntaxKeywordColor, masked);
                i = end;
            } else {
                i++;
            }
        }
    }


    void highlightKeywords(String text, String[] keywords, boolean[] masked) {
        if (keywords == null || keywords.length == 0) {
            return;
        }
        for (String keyword : keywords) {
            if (keyword == null || keyword.isEmpty()) {
                continue;
            }
            int index = 0;
            while (index <= text.length() - keyword.length()) {
                int match = text.indexOf(keyword, index);
                if (match < 0) {
                    break;
                }
                int end = match + keyword.length();
                if (isKeywordMatch(text, match, keyword, masked)) {
                    addSyntaxHighlight(match, end, editor.syntaxKeywordColor, masked);
                }
                index = match + Math.max(1, keyword.length());
            }
        }
    }


    boolean isKeywordMatch(String text, int start, String keyword, boolean[] masked) {
        int end = start + keyword.length();
        if (start < 0 || end > text.length() || isMasked(masked, start, end)) {
            return false;
        }
        boolean needsLeftBoundary = isIdentifierChar(keyword.charAt(0));
        boolean needsRightBoundary = isIdentifierChar(keyword.charAt(keyword.length() - 1));
        if (needsLeftBoundary && start > 0 && isIdentifierChar(text.charAt(start - 1))) {
            return false;
        }
        if (needsRightBoundary && end < text.length() && isIdentifierChar(text.charAt(end))) {
            return false;
        }
        return true;
    }


    void highlightComments(String text, FileType fileType, boolean[] masked) {
        String[] linePrefixes = lineCommentPrefixesFor(fileType);
        String[][] blockPairs = blockCommentPairsFor(fileType);
        int i = 0;
        while (i < text.length()) {
            if (masked[i]) {
                i++;
                continue;
            }

            boolean matched = false;
            for (String prefix : linePrefixes) {
                if (matchesAt(text, i, prefix)) {
                    int end = i + prefix.length();
                    while (end < text.length() && text.charAt(end) != '\n') {
                        end++;
                    }
                    addSyntaxHighlight(i, end, editor.syntaxCommentColor, masked);
                    i = Math.max(i + 1, end);
                    matched = true;
                    break;
                }
            }
            if (matched) {
                continue;
            }

            for (String[] pair : blockPairs) {
                String open = pair[0];
                String close = pair[1];
                if (!matchesAt(text, i, open)) {
                    continue;
                }
                int closeIndex = text.indexOf(close, i + open.length());
                int end = closeIndex < 0 ? text.length() : closeIndex + close.length();
                addSyntaxHighlight(i, end, editor.syntaxCommentColor, masked);
                i = Math.max(i + 1, end);
                matched = true;
                break;
            }
            if (!matched) {
                i++;
            }
        }
    }


    void highlightStrings(String text, FileType fileType, boolean[] masked) {
        int i = 0;
        while (i < text.length()) {
            if (masked[i]) {
                i++;
                continue;
            }

            if ((fileType == FileType.JAVA || fileType == FileType.KOTLIN || fileType == FileType.SWIFT) && matchesAt(text, i, "\"\"\"")) {
                int closeIndex = text.indexOf("\"\"\"", i + 3);
                int end = closeIndex < 0 ? text.length() : closeIndex + 3;
                addSyntaxHighlight(i, end, editor.syntaxStringColor, masked);
                i = Math.max(i + 1, end);
                continue;
            }

            if (fileType == FileType.PYTHON && (matchesAt(text, i, "\"\"\"") || matchesAt(text, i, "'''"))) {
                String delimiter = matchesAt(text, i, "\"\"\"") ? "\"\"\"" : "'''";
                int closeIndex = text.indexOf(delimiter, i + delimiter.length());
                int end = closeIndex < 0 ? text.length() : closeIndex + delimiter.length();
                addSyntaxHighlight(i, end, editor.syntaxStringColor, masked);
                i = Math.max(i + 1, end);
                continue;
            }

            char c = text.charAt(i);
            if (!isStringDelimiter(fileType, c)) {
                i++;
                continue;
            }

            boolean multiline = c == '`';
            int end = i + 1;
            boolean escaped = false;
            while (end < text.length()) {
                char current = text.charAt(end);
                if (!multiline && current == '\n') {
                    break;
                }
                if (!escaped && current == c) {
                    end++;
                    break;
                }
                if (current == '\\' && !escaped) {
                    escaped = true;
                } else {
                    escaped = false;
                }
                end++;
            }
            addSyntaxHighlight(i, Math.max(i + 1, end), editor.syntaxStringColor, masked);
            i = Math.max(i + 1, end);
        }
    }


    void highlightTrailingWhitespace(Highlighter highlighter, String text) {
        Highlighter.HighlightPainter trailingPainter = new DefaultHighlighter.DefaultHighlightPainter(new Color(0x80FF4444, true));
        int lineStart = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                int trailStart = i;
                while (trailStart > lineStart && (text.charAt(trailStart - 1) == ' ' || text.charAt(trailStart - 1) == '\t')) {
                    trailStart--;
                }
                if (trailStart < i) {
                    try {
                        editor.syntaxHighlightTags.add(highlighter.addHighlight(trailStart, i, trailingPainter));
                    } catch (BadLocationException ignored) {}
                }
                lineStart = i + 1;
            }
        }
    }


    void highlightScopeRules(String text, FileType fileType, boolean[] masked) {
        List<SyntaxHighlightService.SyntaxRule> rules = editor.syntaxHighlightService.scopeRulesFor(fileType);
        for (SyntaxHighlightService.SyntaxRule rule : rules) {
            java.util.regex.Matcher m = rule.pattern.matcher(text);
            while (m.find()) {
                int start = m.start();
                int end = m.end();
                if (start < masked.length && masked[start]) continue;
                Color color;
                switch (rule.scope) {
                    case "type": color = editor.configManager.getSyntaxTypeColor(); break;
                    case "function": color = editor.configManager.getSyntaxFunctionColor(); break;
                    case "constant": color = editor.configManager.getSyntaxConstantColor(); break;
                    case "annotation": color = editor.configManager.getSyntaxAnnotationColor(); break;
                    case "number": color = editor.configManager.getSyntaxNumberColor(); break;
                    default: continue;
                }
                editor.syntaxForegroundSpans.add(new SyntaxSpan(start, Math.min(end, text.length()), color));
            }
        }
    }


    void highlightNumbers(String text, boolean[] masked) {
        int i = 0;
        while (i < text.length()) {
            if (masked[i]) {
                i++;
                continue;
            }
            if (!Character.isDigit(text.charAt(i)) || (i > 0 && isIdentifierChar(text.charAt(i - 1)))) {
                i++;
                continue;
            }

            int start = i;
            int end = i + 1;
            while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                end++;
            }
            if (end + 1 < text.length() && text.charAt(end) == '.' && Character.isDigit(text.charAt(end + 1))) {
                end++;
                while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                    end++;
                }
            }
            if (end < text.length() && (text.charAt(end) == 'e' || text.charAt(end) == 'E')) {
                int exponent = end + 1;
                if (exponent < text.length() && (text.charAt(exponent) == '+' || text.charAt(exponent) == '-')) {
                    exponent++;
                }
                if (exponent < text.length() && Character.isDigit(text.charAt(exponent))) {
                    end = exponent + 1;
                    while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                        end++;
                    }
                }
            }
            if (end >= text.length() || !isIdentifierChar(text.charAt(end))) {
                addSyntaxHighlight(start, end, editor.syntaxNumberColor, masked);
            }
            i = Math.max(i + 1, end);
        }
    }


    void addSyntaxHighlight(int start, int end, Color color, boolean[] masked) {
        if (start < 0 || end <= start || start >= masked.length) {
            return;
        }
        int safeEnd = Math.min(end, masked.length);
        if (isMasked(masked, start, safeEnd)) {
            return;
        }
        editor.syntaxForegroundSpans.add(new SyntaxSpan(start, safeEnd, color));
        markMasked(masked, start, safeEnd);
    }


    boolean isMasked(boolean[] masked, int start, int end) {
        for (int i = start; i < end && i < masked.length; i++) {
            if (masked[i]) {
                return true;
            }
        }
        return false;
    }


    void markMasked(boolean[] masked, int start, int end) {
        for (int i = Math.max(0, start); i < end && i < masked.length; i++) {
            masked[i] = true;
        }
    }


    boolean matchesAt(String text, int index, String token) {
        if (token == null || token.isEmpty() || index < 0 || index + token.length() > text.length()) {
            return false;
        }
        return text.regionMatches(index, token, 0, token.length());
    }


    boolean isIdentifierChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }


    boolean isStringDelimiter(FileType fileType, char c) {
        return editor.syntaxHighlightService.isStringDelimiter(fileType, c);
    }


    String[] lineCommentPrefixesFor(FileType fileType) {
        return editor.syntaxHighlightService.lineCommentPrefixesFor(fileType);
    }


    String[][] blockCommentPairsFor(FileType fileType) {
        return editor.syntaxHighlightService.blockCommentPairsFor(fileType);
    }


    void updateSubstitutePreview() {
        clearSubstitutePreview();
        if (editor.editorState.mode != EditorMode.COMMAND || editor.editorState.commandBuffer == null || !editor.editorState.commandBuffer.startsWith(":")) {
            return;
        }

        String command = editor.editorState.commandBuffer.substring(1);
        SubstitutePreview preview = parseSubstitutePreview(command);
        if (preview == null || preview.pattern.isEmpty()) {
            return;
        }

        try {
            int startOffset = editor.writingArea.getLineStartOffset(Math.max(0, preview.startLine));
            int endLine = Math.min(editor.writingArea.getLineCount() - 1, preview.endLine);
            int endOffset = editor.writingArea.getLineEndOffset(endLine);
            String text = editor.writingArea.getText();
            String region = text.substring(startOffset, endOffset);
            Highlighter highlighter = editor.writingArea.getHighlighter();
            try {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile(preview.pattern).matcher(region);
                while (m.find()) {
                    int ms = startOffset + m.start();
                    int me = startOffset + m.end();
                    if (me > endOffset) break;
                    editor.substitutePreviewTags.add(highlighter.addHighlight(ms, me, editor.substitutePreviewPainter));
                }
            } catch (java.util.regex.PatternSyntaxException e) {
                int searchFrom = startOffset;
                while (searchFrom <= endOffset - preview.pattern.length()) {
                    int match = text.indexOf(preview.pattern, searchFrom);
                    if (match < 0 || match >= endOffset) break;
                    editor.substitutePreviewTags.add(highlighter.addHighlight(match, match + preview.pattern.length(), editor.substitutePreviewPainter));
                    searchFrom = match + Math.max(1, preview.pattern.length());
                }
            }
        } catch (BadLocationException ignored) {
        }
    }


    void clearSubstitutePreview() {
        Highlighter highlighter = editor.writingArea.getHighlighter();
        for (Object tag : editor.substitutePreviewTags) {
            highlighter.removeHighlight(tag);
        }
        editor.substitutePreviewTags.clear();
    }


    SubstitutePreview parseSubstitutePreview(String command) {
        String working = command;
        int startLine = getCurrentCaretLine();
        int endLine = startLine;

        if (working.startsWith("%")) {
            startLine = 0;
            endLine = Math.max(0, editor.writingArea.getLineCount() - 1);
            working = working.substring(1);
        } else {
            int rangeEnd = findRangeCommandStart(working);
            if (rangeEnd > 0) {
                String rangePart = working.substring(0, rangeEnd);
                String[] parts = rangePart.split(",", -1);
                try {
                    if (parts.length == 2) {
                        startLine = Math.max(0, Integer.parseInt(parts[0]) - 1);
                        endLine = Math.max(startLine, Integer.parseInt(parts[1]) - 1);
                    } else if (parts.length == 1) {
                        startLine = Math.max(0, Integer.parseInt(parts[0]) - 1);
                        endLine = startLine;
                    }
                    working = working.substring(rangeEnd);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (!working.startsWith("s/")) {
            return null;
        }

        String[] parts = working.substring(2).split("/", -1);
        if (parts.length == 0) {
            return null;
        }
        return new SubstitutePreview(parts[0], startLine, endLine);
    }


    int findRangeCommandStart(String command) {
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (!Character.isDigit(c) && c != ',') {
                return i;
            }
        }
        return -1;
    }


    int getCurrentCaretLine() {
        try {
            return editor.writingArea.getLineOfOffset(editor.writingArea.getCaretPosition());
        } catch (BadLocationException e) {
            return 0;
        }
    }

}
