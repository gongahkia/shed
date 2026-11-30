package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class VersionedTextSnapshotTest {
    private static java.util.Set<String> sources(VersionedTextSnapshot snapshot) throws Exception {
        var sources=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<String,Boolean>());
        var root=VersionedTextSnapshot.class.getDeclaredField("root");root.setAccessible(true);
        collectSources(root.get(snapshot),sources);return sources;
    }
    private static Object field(Object value,String name) throws Exception {
        var field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);
    }
    private static void collectSources(Object node,java.util.Set<String> result) throws Exception {
        if(node==null)return;
        result.add((String)field(field(node,"text"),"source"));
        collectSources(field(node,"left"),result);collectSources(field(node,"right"),result);
    }

    @Test void sharesInitialTextAndReclaimsObsoleteBackingAfterLargeDeletion() throws Exception {
        String source="α😀 é\n".repeat(30000);
        var original=VersionedTextSnapshot.of(source);
        assertEquals(1,sources(original).size());assertSame(source,sources(original).iterator().next());
        String replacement="fresh\n".repeat(30000);
        var swapped=original.replace(0,source.length(),replacement);
        assertEquals(1,sources(swapped).size());assertSame(replacement,sources(swapped).iterator().next());
        assertSame(replacement,swapped.text());assertEquals(original.version()+1,swapped.version());
        var changed=original.replace(8191,3,"inserted\n");
        assertEquals(source.substring(0,8191)+"inserted\n"+source.substring(8194),changed.text());
        assertTrue(sources(changed).contains(source));
        var shortened=changed.replace(0,changed.length()-7,"");
        assertEquals(changed.text().substring(changed.length()-7),shortened.text());
        assertEquals(changed.version()+1,shortened.version());
        assertFalse(sources(shortened).contains(source));assertEquals(source,original.text());
    }

    @Test void repeatedSmallDeletesBoundBackingAndKeepUnicodePositionQueriesCorrect() throws Exception {
        String reference="λ😀 é\n".repeat(15000);var snapshot=VersionedTextSnapshot.of(reference);
        for(int i=0;i<180;i++){
            int removed=Math.min(701,reference.length());String added=i%3==0?"α\n😀":"";
            snapshot=snapshot.replace(0,removed,added);reference=added+reference.substring(removed);
            assertEquals(reference,snapshot.text());
            long backing=sources(snapshot).stream().mapToLong(String::length).sum();
            assertTrue(backing<=reference.length()*1.5+8192,"obsolete backing must remain bounded");
            for(int at:new int[]{0,reference.length()/2,reference.length()})assertEquals(positionAt(reference,at),snapshot.positionAt(at));
        }
    }
    @Test
    void tracksLinesPositionsAndReplacementAcrossChunkBoundaries() {
        String source = "alpha\nbeta\ngamma\n" + "x".repeat(9000) + "\nomega";
        VersionedTextSnapshot snapshot = VersionedTextSnapshot.of(source);

        assertEquals(source, snapshot.text());
        assertEquals(5, snapshot.lineCount());
        assertEquals(new VersionedTextSnapshot.Position(1, 2), snapshot.positionAt(8));
        assertEquals(11, snapshot.lineStartOffset(2));
        assertEquals(16, snapshot.lineEndOffset(2));
        assertEquals("gamma", snapshot.line(2));

        VersionedTextSnapshot updated = snapshot.replace(6, 4, "B\nB");
        assertEquals("alpha\nB\nB\ngamma\n" + "x".repeat(9000) + "\nomega", updated.text());
        assertEquals(snapshot.version() + 1, updated.version());
        assertEquals(new VersionedTextSnapshot.Position(3, 0), updated.positionAt(10));
    }

    @Test
    void agreesWithStringReferenceAfterRandomizedEdits() {
        Random random = new Random(7364519L);
        String reference = "first\nsecond\nthird";
        VersionedTextSnapshot snapshot = VersionedTextSnapshot.of(reference);

        for (int iteration = 0; iteration < 800; iteration++) {
            int offset = random.nextInt(reference.length() + 1);
            int removedLength = random.nextInt(reference.length() - offset + 1);
            String inserted = randomText(random);
            reference = reference.substring(0, offset) + inserted + reference.substring(offset + removedLength);
            snapshot = snapshot.replace(offset, removedLength, inserted);

            assertEquals(reference, snapshot.text(), "iteration=" + iteration);
            assertEquals(lineCount(reference), snapshot.lineCount(), "iteration=" + iteration);
            for (int probe = 0; probe <= reference.length(); probe += Math.max(1, reference.length() / 11)) {
                assertEquals(positionAt(reference, probe), snapshot.positionAt(probe), "position iteration=" + iteration);
            }
            for (int line = 0; line < snapshot.lineCount(); line++) {
                int start = lineStart(reference, line);
                int end = lineEnd(reference, line);
                assertEquals(start, snapshot.lineStartOffset(line), "line start iteration=" + iteration);
                assertEquals(end, snapshot.lineEndOffset(line), "line end iteration=" + iteration);
                assertEquals(end, snapshot.offsetAt(line, Integer.MAX_VALUE), "line end position iteration=" + iteration);
            }
        }
    }

    private static String randomText(Random random) {
        int length = random.nextInt(14);
        StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            int kind = random.nextInt(8);
            result.append(kind == 0 ? '\n' : (char) ('a' + kind));
        }
        return result.toString();
    }

    private static int lineCount(String value) {
        return (int) value.chars().filter(character -> character == '\n').count() + 1;
    }

    private static VersionedTextSnapshot.Position positionAt(String value, int offset) {
        int line = 0;
        int lineStart = 0;
        for (int index = 0; index < offset; index++) {
            if (value.charAt(index) == '\n') {
                line++;
                lineStart = index + 1;
            }
        }
        return new VersionedTextSnapshot.Position(line, offset - lineStart);
    }

    private static int lineStart(String value, int line) {
        if (line == 0) return 0;
        int seen = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '\n' && ++seen == line) return index + 1;
        }
        return value.length();
    }

    private static int lineEnd(String value, int line) {
        int start = lineStart(value, line);
        int end = value.indexOf('\n', start);
        return end < 0 ? value.length() : end;
    }
}
