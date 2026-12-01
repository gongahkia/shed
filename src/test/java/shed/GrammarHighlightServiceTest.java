package shed;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GrammarHighlightServiceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void keepsKeywordsOutOfStringsAndComments() throws Exception {
        String text = "class Demo { String value = \"if\"; // return\\nvoid run() {}\\n}".replace("\\n", "\n");
        List<GrammarHighlightService.Token> tokens = highlight("Demo.java", text);

        assertTrue(has(tokens, text, "class", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(tokens, text, "\"if\"", GrammarHighlightService.Scope.STRING));
        assertTrue(has(tokens, text, "// return", GrammarHighlightService.Scope.COMMENT));
        assertFalse(has(tokens, text, "if", GrammarHighlightService.Scope.KEYWORD));
    }

    @Test
    void invalidatesOnlyAffectedSuffixAfterMultilineCommentChanges() throws Exception {
        FileBuffer buffer = buffer("Demo.java", "/* open\nstill");
        GrammarHighlightService service = new GrammarHighlightService();
        service.highlight(buffer, buffer.getContent(), FileType.JAVA);

        String updated = "/* open */\nclass Demo {}";
        List<GrammarHighlightService.Token> tokens = service.highlight(buffer, updated, FileType.JAVA);

        assertTrue(has(tokens, updated, "class", GrammarHighlightService.Scope.KEYWORD));
    }

    @Test
    void recognizesHtmlEmbeddedScriptAndMarkdownFences() throws Exception {
        String html = "<script>const value = 1;</script>";
        assertTrue(has(highlight("page.html", html), html, "const", GrammarHighlightService.Scope.KEYWORD));

        String markdown = "```java\nclass Demo {}\n```";
        assertTrue(has(highlight("notes.md", markdown), markdown, "class", GrammarHighlightService.Scope.KEYWORD));
    }

    @Test
    void lexesCommonConfigurationSqlAndShellFilesWithoutEnablingAnLsp() throws Exception {
        String yaml = "enabled: true # local comment";
        assertTrue(has(highlight("service.yaml", yaml), yaml, "true", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("service.yaml", yaml), yaml, "# local comment", GrammarHighlightService.Scope.COMMENT));

        String toml = "enabled = false # local comment";
        assertTrue(has(highlight("config.toml", toml), toml, "false", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("config.toml", toml), toml, "# local comment", GrammarHighlightService.Scope.COMMENT));

        String sql = "SELECT id FROM users -- local comment";
        assertTrue(has(highlight("query.sql", sql), sql, "SELECT", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("query.sql", sql), sql, "-- local comment", GrammarHighlightService.Scope.COMMENT));

        String shell = "if true; then # local comment";
        assertTrue(has(highlight("deploy.sh", shell), shell, "if", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("deploy.sh", shell), shell, "# local comment", GrammarHighlightService.Scope.COMMENT));

        String cmake = "CMAKE_MINIMUM_REQUIRED(VERSION 3.21) # local comment";
        assertTrue(has(highlight("CMakeLists.txt", cmake), cmake, "CMAKE_MINIMUM_REQUIRED", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("CMakeLists.txt", cmake), cmake, "# local comment", GrammarHighlightService.Scope.COMMENT));
    }

    @Test
    void lexesAdditionalLanguageFilesWithoutClaimingGrammarOrServerParity() throws Exception {
        String kotlin = "class Engine { fun run() { val value = 1 } // local comment }";
        assertTrue(has(highlight("Engine.kt", kotlin), kotlin, "fun", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("Engine.kt", kotlin), kotlin, "// local comment }", GrammarHighlightService.Scope.COMMENT));

        String csharp = "[Fact]\npublic class Engine { public void Run() {} // local comment }";
        assertTrue(has(highlight("Engine.cs", csharp), csharp, "[Fact", GrammarHighlightService.Scope.ANNOTATION));
        assertTrue(has(highlight("Engine.cs", csharp), csharp, "// local comment }", GrammarHighlightService.Scope.COMMENT));

        String php = "#[Route]\nclass Engine { public function run() {} # local comment }";
        assertTrue(has(highlight("index.php", php), php, "#[Route]", GrammarHighlightService.Scope.ANNOTATION));
        assertTrue(has(highlight("index.php", php), php, "function", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("index.php", php), php, "# local comment }", GrammarHighlightService.Scope.COMMENT));

        String ruby = "class Engine\n  def run\n  end\nend # local comment";
        assertTrue(has(highlight("engine.rb", ruby), ruby, "def", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("engine.rb", ruby), ruby, "# local comment", GrammarHighlightService.Scope.COMMENT));

        String swift = "struct Engine { func run() {} }\nlet message = \"\"\"one\ntwo\"\"\"";
        assertTrue(has(highlight("Engine.swift", swift), swift, "func", GrammarHighlightService.Scope.KEYWORD));
        assertTrue(has(highlight("Engine.swift", swift), swift, "two\"\"\"", GrammarHighlightService.Scope.STRING));
    }

    @Test
    void virtualizedCodeRangeRetainsMultilineCommentState() {
        String text = "class Demo {\n/* open\nstill comment\n*/\nint value = 1;\n}";
        int start = text.indexOf("still comment");
        int end = start + "still comment".length();

        List<GrammarHighlightService.Token> tokens = new GrammarHighlightService().highlightViewport(text, FileType.JAVA, start, end);

        assertTrue(has(tokens, text, "still comment", GrammarHighlightService.Scope.COMMENT));
    }

    @Test
    void visiblePrefixProducesTheSameTokensAndCanCancelStaleWork() {
        String visible = "/* open\nstill comment\n*/\nclass Demo {}";
        String text = visible + "\nclass Later {}\n".repeat(1_000);
        GrammarHighlightService grammar = new GrammarHighlightService();

        assertEquals(grammar.highlightViewport(text, FileType.JAVA, 0, visible.length()),
            grammar.highlightViewport(visible, FileType.JAVA, 0, visible.length()));
        assertTrue(grammar.highlightViewport(text, FileType.JAVA, 0, visible.length(), () -> true).isEmpty());
    }

    @Test
    void reusesTheUntouchedTailAcrossAnEditBurstAndStillMatchesAFullScan() {
        var grammar = new GrammarHighlightService();
        var cache = new GrammarHighlightService.LexicalCache(FileType.JAVA);
        var original = VersionedTextSnapshot.of("class Demo { int value = 1; } // note\n".repeat(16_000));
        var cold = compareTail(grammar, cache, original);
        var first = original.replace(6, 4, "Changed");
        cache.changed(original, first, 6, 4);
        var second = first.replace(6, 7, "Final");
        cache.changed(first, second, 6, 7);
        var warm = compareTail(grammar, cache, second);
        assertTrue(warm.scannedCharacters() < cold.scannedCharacters() / 10, "expected suffix reuse across the burst");

        var openComment = second.replace(0, 0, "/*\n");
        cache.changed(second, openComment, 0, 0);
        var changed = openComment.replace(6, 3, "SS");
        cache.changed(openComment, changed, 6, 3);
        assertTrue(compareTail(grammar, cache, changed).tokens().stream()
            .allMatch(token -> token.scope() == GrammarHighlightService.Scope.COMMENT));
    }

    @Test
    void cancelledViewportScanKeepsOnlyVerifiedCheckpointProgress() {
        var grammar = new GrammarHighlightService();
        var cache = new GrammarHighlightService.LexicalCache(FileType.JAVA);
        var text = VersionedTextSnapshot.of("class Demo { int value = 1; }\n".repeat(16_000));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        int from = text.lineStartOffset(15_998);
        long generation = cache.bind(text);
        assertEquals(null, grammar.highlightCached(text, from, text.length(), cache, generation, () -> calls.incrementAndGet() > 2000));
        assertTrue(cache.checkpointCount() > 1);
        assertTrue(compareTail(grammar, cache, text).scanStart() > 0);
    }

    @Test
    void idleCheckpointSlicesAccelerateADeepJumpAndRespectMultilineEdits() {
        var grammar = new GrammarHighlightService();
        var before = VersionedTextSnapshot.of("public class Sample {} // comment\n".repeat(24_000));
        var cache = new GrammarHighlightService.LexicalCache(FileType.JAVA);
        long generation = cache.bind(before);
        while (grammar.warmCheckpoints(before, cache, generation, 4096, () -> false)) { }
        assertEquals(before.lineCount() - 1, cache.lastVerifiedLine(before, generation));
        var warm = compareTail(grammar, cache, before);
        assertTrue(warm.scannedLines() < 256);

        var after = before.replace(0, 0, "/*\n");
        cache.changed(before, after, 0, 0);
        assertFalse(grammar.warmCheckpoints(before, cache, generation, 4096, () -> false));
        while (grammar.warmCheckpoints(after, cache, cache.bind(after), 4096, () -> false)) { }
        assertTrue(compareTail(grammar, cache, after).tokens().stream()
            .allMatch(token -> token.scope() == GrammarHighlightService.Scope.COMMENT));
    }

    @Test
    void aWarmSliceRetainsProgressBeforeTheFirstRegularCheckpoint() {
        var grammar = new GrammarHighlightService();
        var text = VersionedTextSnapshot.of("class Sample {}\n".repeat(24_000));
        var cache = new GrammarHighlightService.LexicalCache(FileType.JAVA);
        long generation = cache.bind(text);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(grammar.warmCheckpoints(text, cache, generation, 4096, () -> calls.incrementAndGet() > 40));
        int interruptedAt = cache.lastVerifiedLine(text, generation);
        assertTrue(interruptedAt > 0 && interruptedAt < 128);
        while (grammar.warmCheckpoints(text, cache, generation, 4096, () -> false)) { }
        assertTrue(compareTail(grammar, cache, text).scannedLines() < 256);
    }

    private GrammarHighlightService.LexicalResult compareTail(GrammarHighlightService grammar,
            GrammarHighlightService.LexicalCache cache, VersionedTextSnapshot text) {
        int start = text.lineStartOffset(text.lineCount() - 3);
        var result = grammar.highlightCached(text, start, text.length(), cache, cache.bind(text), () -> false);
        assertEquals(grammar.highlightViewport(text.text(), FileType.JAVA, start, text.length()), result.tokens());
        return result;
    }

    private List<GrammarHighlightService.Token> highlight(String name, String text) throws Exception {
        FileBuffer buffer = buffer(name, text);
        return new GrammarHighlightService().highlight(buffer, text, buffer.getFileType());
    }

    private FileBuffer buffer(String name, String text) throws Exception {
        Path file = temporaryDirectory.resolve(name);
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return new FileBuffer(file.toFile());
    }

    private boolean has(List<GrammarHighlightService.Token> tokens, String text, String value, GrammarHighlightService.Scope scope) {
        return tokens.stream().anyMatch(token -> token.scope() == scope && text.substring(token.start(), token.end()).equals(value));
    }
}
