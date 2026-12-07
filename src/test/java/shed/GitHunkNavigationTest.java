package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

public class GitHunkNavigationTest {
    @Test
    void parsesUnifiedDiffRangesForDocumentNavigation() {
        String diff = "@@ -4,2 +4,3 @@ method\n-old\n+new\n+extra\n@@ -12 +13 @@\n-old\n+new\n@@ -20,3 +20,0 @@ removed\n-old\n";

        List<GitHunkNavigation.Hunk> hunks = GitHunkNavigation.parse(diff);

        assertEquals(3, hunks.size());
        assertEquals(4, hunks.get(0).targetLine());
        assertEquals(13, hunks.get(1).targetLine());
        assertEquals(20, hunks.get(2).targetLine());
        assertTrue(hunks.get(0).toString().contains("method"));
    }
    @Test
    void picksOneStagingHunkWithoutTheFileModeChange() {
        String header = "diff --git a/file b/file\nold mode 100644\nnew mode 100755\n--- a/file\n+++ b/file\n";
        String first = "@@ -1 +1 @@\n-old\n+new\n";
        String second = "@@ -10 +10 @@\n-before\n+after\n";
        assertEquals("diff --git a/file b/file\n--- a/file\n+++ b/file\n" + second,
            GitHunkNavigation.patchAt(header + first + second, 1));
        org.junit.jupiter.api.Assertions.assertNull(GitHunkNavigation.patchAt(header + first + second, 2));
    }

}
