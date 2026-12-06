package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DiffStyleTest {
    @Test void ampStyleKeepsARepeatedBlockTogether() {
        String before = "flush();\n}\nclose();\naudit();\nstart();\nstart();\nflush();\nflush();\n}\nclose();\naudit();\nif (x) {\n";
        String after = "start();\nflush();\n}\nclose();\naudit();\n";
        String contiguousContext = "\n flush();\n }\n close();\n audit();\n";
        assertTrue(DiffStyle.AMP.format(before, after).contains(contiguousContext));
        assertFalse(DiffStyle.GIT.format(before, after).contains(contiguousContext));
    }

    @Test void localDiffRetainsLineEndingAndUnicodeChanges() {
        for (var style : DiffStyle.values()) {
            assertTrue(style.format("🙂\n", "🙂").contains("\\ No newline at end of file"));
            assertTrue(style.format("\ud800", "?").contains("-\\ud800"));
            assertTrue(style.format("", "added\n").contains("@@ -0,0 +1 @@\n+added\n"));
        }
    }

    @Test void nativeGitUsesTheSelectedAlignmentEvenWithRepositoryDiffSettings() {
        var command = new ArrayList<>(List.of("git", "diff"));
        DiffStyle.GIT.addGitOptions(command);
        assertEquals(List.of("git", "diff", "--diff-algorithm=myers"), command);
        command.removeLast();
        DiffStyle.AMP.addGitOptions(command);
        assertEquals(List.of("git", "diff", "--diff-algorithm=histogram"), command);
    }
}
