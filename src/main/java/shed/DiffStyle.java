package shed;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;

enum DiffStyle {
    AMP("amp", "Amp-style", DiffAlgorithm.SupportedAlgorithm.HISTOGRAM),
    GIT("git", "Git", DiffAlgorithm.SupportedAlgorithm.MYERS);

    static final String KEY = "diff.style";
    private static final long MAX_LINE_PAIRS = 2_000_000;

    final String value;
    final String label;
    private final DiffAlgorithm.SupportedAlgorithm algorithm;

    DiffStyle(String value, String label, DiffAlgorithm.SupportedAlgorithm algorithm) {
        this.value = value;
        this.label = label;
        this.algorithm = algorithm;
    }

    static DiffStyle parse(String value) {
        for (var style : values()) if (style.value.equals(value)) return style;
        return null;
    }

    void addGitOptions(List<String> command) {
        command.add("--diff-algorithm=" + algorithm.name().toLowerCase(Locale.ROOT));
    }

    String format(String before, String after) {
        var diff = compare(before, after);
        var output = new ByteArrayOutputStream();
        try (var formatter = new DiffFormatter(output)) {
            formatter.format(diff.edits(), diff.left(), diff.right());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    TextDiff compare(String before, String after) {
        if (before.codePoints().anyMatch(DiffStyle::unpairedSurrogate)
            || after.codePoints().anyMatch(DiffStyle::unpairedSurrogate)) {
            before = escapeMalformedText(before);
            after = escapeMalformedText(after);
        }
        var left = new RawText(before.getBytes(StandardCharsets.UTF_8));
        var right = new RawText(after.getBytes(StandardCharsets.UTF_8));
        var comparator = RawTextComparator.DEFAULT;
        var changed = comparator.reduceCommonStartEnd(left, right, new Edit(0, left.size(), 0, right.size()));
        EditList edits;
        if ((long) changed.getLengthA() * changed.getLengthB() > MAX_LINE_PAIRS) {
            edits = new EditList();
            edits.add(changed);
        } else {
            edits = DiffAlgorithm.getAlgorithm(algorithm).diff(comparator, left, right);
        }
        return new TextDiff(left, right, edits);
    }

    record TextDiff(RawText left, RawText right, EditList edits) { }

    private static boolean unpairedSurrogate(int codePoint) {
        return codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE;
    }

    private static String escapeMalformedText(String text) {
        var escaped = new StringBuilder(text.length());
        text.codePoints().forEach(codePoint -> {
            if (unpairedSurrogate(codePoint)) escaped.append("\\u").append(HexFormat.of().toHexDigits((char) codePoint));
            else if (codePoint == '\\') escaped.append("\\\\");
            else escaped.appendCodePoint(codePoint);
        });
        return escaped.toString();
    }
}
