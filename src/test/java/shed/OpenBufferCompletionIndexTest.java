package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

public class OpenBufferCompletionIndexTest {
    @Test
    void ranksCurrentOpenBufferWordsByFuzzyMatchAndLocality() {
        OpenBufferCompletionIndex index = new OpenBufferCompletionIndex();
        Object first = new Object();
        Object second = new Object();
        index.update(first, index.build("connection requestContext connection"));
        index.update(second, index.build("requestConfig requestContext"));

        List<OpenBufferCompletionIndex.Candidate> matches = index.complete(List.of(first, second), second, "req", 20, 12,
            new FuzzyMatchService());

        assertEquals("requestContext", matches.get(0).word());
        assertTrue(matches.stream().anyMatch(candidate -> candidate.word().equals("requestConfig")));
    }

    @Test
    void excludesNumericLiteralsFromIdentifierCompletionIndex() {
        OpenBufferCompletionIndex index = new OpenBufferCompletionIndex();

        var words = index.build("value 12345 _private");

        assertTrue(words.containsKey("value"));
        assertTrue(words.containsKey("_private"));
        assertTrue(!words.containsKey("12345"));
    }

    @Test
    void updatesChangedLineWordsWithoutRebuildingTheBuffer() {
        OpenBufferCompletionIndex index = new OpenBufferCompletionIndex();
        Object buffer = new Object();
        VersionedTextSnapshot before = VersionedTextSnapshot.of("alpha beta\nGamma");
        VersionedTextSnapshot after = before.replace(6, 4, "better");
        index.update(buffer, before, index.build(before.text()));

        assertTrue(index.applyChange(buffer, new FileBuffer.DocumentTextChange(before, after, 6, 4, "better", true)));
        assertTrue(index.hasSnapshot(buffer, after));
        List<String> matches = index.complete(List.of(buffer), buffer, "be", 10, 12, new FuzzyMatchService())
            .stream().map(OpenBufferCompletionIndex.Candidate::word).toList();
        assertTrue(matches.contains("better"));
        assertFalse(matches.contains("beta"));
    }

    @Test
    void updatesWordsWhenDeletingANewlineJoinsTwoLines() {
        OpenBufferCompletionIndex index = new OpenBufferCompletionIndex();
        Object buffer = new Object();
        VersionedTextSnapshot before = VersionedTextSnapshot.of("alpha\nbeta");
        VersionedTextSnapshot after = before.replace(5, 1, "");
        index.update(buffer, before, index.build(before.text()));

        assertTrue(index.applyChange(buffer, new FileBuffer.DocumentTextChange(before, after, 5, 1, "", true)));
        List<String> matches = index.complete(List.of(buffer), buffer, "alph", 9, 12, new FuzzyMatchService())
            .stream().map(OpenBufferCompletionIndex.Candidate::word).toList();
        assertEquals(List.of("alphabeta"), matches);
    }

    @Test
    void workerViewUsesTheSameRankingAndRejectsAnEditedOrClosedSource() throws Exception {
        var index = new OpenBufferCompletionIndex();
        var matcher = new FuzzyMatchService();
        Object active = new Object(), other = new Object();
        var before = VersionedTextSnapshot.of("requestCache reqValue");
        index.update(active, index.build("requestContext requestContext requestConfig"));
        index.update(other, before, index.build(before.text()));
        var buffers = List.of(active, other);
        var expected = index.complete(buffers, active, "req", 12, 12, matcher);
        var captured = index.capture(buffers, active);
        try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            assertEquals(expected, worker.submit(() -> index.complete(captured, "req", 12, 12, matcher))
                .get(2, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertTrue(index.isCurrent(captured));
        var after = before.replace(0, 7, "previous");
        assertTrue(index.applyChange(other, new FileBuffer.DocumentTextChange(before, after, 0, 7, "previous", true)));
        assertFalse(index.isCurrent(captured));
        var latest = index.capture(buffers, active);
        index.remove(other);
        assertFalse(index.isCurrent(latest));
    }
}
