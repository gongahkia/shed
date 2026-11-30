package shed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.SwingUtilities;

public final class CompletionRankingAudit {
    public static void main(String[] args) throws Exception {
        int words = Integer.parseInt(args[0]);
        StringBuilder fixture = new StringBuilder(words * 22);
        for (int index = 0; index < words; index++) {
            fixture.append("WidgetVariant").append(index).append('\n');
        }
        var index = new OpenBufferCompletionIndex();
        var matcher = new FuzzyMatchService();
        Object buffer = new Object();
        var buffers = List.of(buffer);
        var entries = index.build(fixture.toString());
        if (entries.size() != words) throw new AssertionError("Fixture cardinality");
        index.update(buffer, entries);
        SwingUtilities.invokeAndWait(() -> {
            for (String prefix : List.of("Wid", "wV1", "z9z")) {
                List<OpenBufferCompletionIndex.Candidate> expected =
                    index.complete(buffers, buffer, prefix, 0, 12, matcher);
                if (prefix.equals("z9z") ? !expected.isEmpty() : expected.size() != 12) {
                    throw new AssertionError("Unexpected matches for " + prefix);
                }
                for (int warmup = 0; warmup < 10; warmup++) {
                    index.complete(buffers, buffer, prefix, 0, 12, matcher);
                }
                List<Double> timings = new ArrayList<>();
                for (int sample = 0; sample < 30; sample++) {
                    long start = System.nanoTime();
                    var actual = index.complete(buffers, buffer, prefix, 0, 12, matcher);
                    timings.add((System.nanoTime() - start) / 1_000_000.0);
                    if (!actual.equals(expected)) throw new AssertionError("Unstable rank");
                }
                Collections.sort(timings);
                System.out.println(MiniJson.stringify(java.util.Map.of(
                    "words", words, "prefix", prefix, "samples_ms", timings,
                    "median_ms", (timings.get(14) + timings.get(15)) / 2, "p95_ms", timings.get(28))));
            }
        });
        System.exit(0);
    }
}
