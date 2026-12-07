package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class RecoveryWorkspaceDialogTest {
    @TempDir
    Path tempDir;

    @Test
    void presentsCurrentDiskContentBesideRecoveryContent() throws Exception {
        Path file = tempDir.resolve("notes.txt");
        Files.writeString(file, "current disk text");
        RecoveryJournal.Entry entry = new RecoveryJournal.Entry("file-1", "notes.txt", file.toString(), "recovery text");

        RecoveryWorkspaceDialog.EntryView view = RecoveryWorkspaceDialog.viewsFor(List.of(entry)).get(0);

        assertEquals("Current disk content", view.originalState());
        assertEquals("current disk text", view.originalContent());
        assertEquals("recovery text", view.entry().content());
    }

    @Test
    void labelsMissingAndScratchOriginalContentSafely() {
        RecoveryJournal.Entry missing = new RecoveryJournal.Entry("file-1", "missing.txt", tempDir.resolve("missing.txt").toString(), "recovery");
        RecoveryJournal.Entry scratch = new RecoveryJournal.Entry("scratch-1", "scratch", null, "recovery");
        RecoveryJournal.Entry invalid = new RecoveryJournal.Entry("file-2", "invalid.txt", "\u0000", "recovery");

        List<RecoveryWorkspaceDialog.EntryView> views = RecoveryWorkspaceDialog.viewsFor(List.of(missing, scratch, invalid));

        assertEquals("Original file missing", views.get(0).originalState());
        assertTrue(views.get(0).originalContent().startsWith("Original file is unavailable:"));
        assertEquals("Scratch document", views.get(1).originalState());
        assertEquals("No original file exists for this scratch document.", views.get(1).originalContent());
        assertEquals("Original file unavailable", views.get(2).originalState());
    }
    @Test
    void boundsDiskPreviewWithoutSplittingAUnicodeCharacter() throws Exception {
        Path file = tempDir.resolve("large.txt");
        String prefix = "a".repeat(128 * 1024 - 1);
        String original = prefix + "😀" + "tail";
        Files.writeString(file, original);

        assertEquals(prefix + "\n\n[Preview truncated]", FileVersionPreview.readDisk(file));
        assertEquals(original, Files.readString(file));
    }
    @Test
    void usesTheSelectedAlignmentForDiskToDraftChanges() throws Exception {
        Path file = tempDir.resolve("repeated.txt");
        String disk = "flush();\n}\nclose();\naudit();\nstart();\nstart();\nflush();\nflush();\n}\nclose();\naudit();\nif (x) {\n";
        String draft = "start();\nflush();\n}\nclose();\naudit();\n";
        Files.writeString(file, disk);
        var view = RecoveryWorkspaceDialog.viewFor(new RecoveryJournal.Entry("file-1", "repeated.txt", file.toString(), draft));

        assertEquals(DiffStyle.AMP.format(disk, draft), view.patch(DiffStyle.AMP));
        assertEquals(DiffStyle.GIT.format(disk, draft), view.patch(DiffStyle.GIT));
        org.junit.jupiter.api.Assertions.assertNotEquals(view.patch(DiffStyle.AMP), view.patch(DiffStyle.GIT));
    }

    @Test
    void alignsSideBySideChangesAndMarksOnlyRealEdits() {
        var comparison = FileVersionPreview.SideBySide.compare(
            FileVersionPreview.bound("old title\nshared\nremoved\nlast\n"),
            FileVersionPreview.bound("new title\nshared\nlast\nadded\n"));

        assertEquals("old title\nshared\nremoved\nlast\n\n", comparison.disk().text());
        assertEquals("new title\nshared\n\nlast\nadded\n", comparison.draft().text());
        assertEquals(List.of("old title\n", "removed\n"), changedText(comparison.disk()));
        assertEquals(List.of("new title\n", "added\n"), changedText(comparison.draft()));
    }

    @Test
    void showsMissingNewlineOnTheAffectedSide() {
        var comparison = FileVersionPreview.SideBySide.compare(
            FileVersionPreview.bound("same\n"), FileVersionPreview.bound("same"));

        assertEquals("same\n", comparison.disk().text());
        assertEquals("same\n\\ No newline at end of file\n", comparison.draft().text());
        assertEquals(List.of("same\n"), changedText(comparison.draft()));
    }

    private static List<String> changedText(FileVersionPreview.ComparisonColumn column) {
        return column.changes().stream().map(change -> column.text().substring(change.start(), change.end())).toList();
    }

    @Test
    void reportsEqualBoundedPreviewsWithoutClaimingTheEntireFilesMatch() throws Exception {
        Path file = tempDir.resolve("large.txt");
        String shared = "a".repeat(128 * 1024);
        Files.writeString(file, shared + "disk ending");
        var view = RecoveryWorkspaceDialog.viewFor(new RecoveryJournal.Entry("file-1", "large.txt",
            file.toString(), shared + "recovered ending"));
        assertEquals("No differences in the previewed text.", view.patch(DiffStyle.AMP));
    }
}
