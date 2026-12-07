package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.swing.text.PlainDocument;
import org.junit.jupiter.api.Test;

public class BoundedUndoManagerTest {
    @Test
    void historyListsRetainedEditsAndIdentifiesTheNextUndoAndRedo() throws Exception {
        var document = new PlainDocument();
        var manager = new BoundedUndoManager(new UndoHistoryPolicy(3, 1024));
        document.addUndoableEditListener(manager);
        for (String edit : List.of("a", "b", "c", "d")) append(document, edit);
        manager.undo();

        var history = manager.recentHistory(2);
        assertEquals(List.of(3, 2), history.stream().map(BoundedUndoManager.HistoryEntry::number).toList());
        assertEquals(List.of("Next redo", "Next undo"), history.stream().map(BoundedUndoManager.HistoryEntry::position).toList());
        assertTrue(history.stream().noneMatch(entry -> entry.edit().isBlank()));
        assertEquals("abc", document.getText(0, document.getLength()));
    }

    @Test
    void evictsOldestEditsAtEntryLimitWhileRetainedUndoRemainsValid() throws Exception {
        PlainDocument document = new PlainDocument();
        BoundedUndoManager manager = new BoundedUndoManager(new UndoHistoryPolicy(3, 1024));
        document.addUndoableEditListener(manager);

        append(document, "a");
        append(document, "b");
        append(document, "c");
        append(document, "d");

        assertEquals(3, manager.retainedEditCount());
        assertTrue(manager.retainedBytes() <= 1024);
        manager.undo();
        manager.undo();
        manager.undo();
        assertEquals("a", document.getText(0, document.getLength()));
        assertFalse(manager.canUndo());
        manager.redo();
        manager.redo();
        manager.redo();
        assertEquals("abcd", document.getText(0, document.getLength()));
    }

    @Test
    void evictsOldestEditsAtByteLimitWhileRetainedUndoRemainsValid() throws Exception {
        PlainDocument document = new PlainDocument();
        BoundedUndoManager manager = new BoundedUndoManager(new UndoHistoryPolicy(10, 80));
        document.addUndoableEditListener(manager);

        append(document, "a");
        append(document, "b");

        assertEquals(1, manager.retainedEditCount());
        assertTrue(manager.retainedBytes() <= 80);
        manager.undo();
        assertEquals("a", document.getText(0, document.getLength()));
        assertFalse(manager.canUndo());
    }

    @Test
    void applyingPolicyToExistingBufferTrimsRetainedHistory() throws Exception {
        ConfigManager config = new ConfigManager();
        config.set("undo.history.max.entries", "3");
        config.set("undo.history.max.bytes", "1024");
        FileBuffer buffer = new FileBuffer((String) null, config);

        append(buffer.getDocument(), "a");
        append(buffer.getDocument(), "b");
        append(buffer.getDocument(), "c");
        append(buffer.getDocument(), "d");
        BoundedUndoManager manager = (BoundedUndoManager) buffer.getUndoManager();
        assertEquals(3, manager.retainedEditCount());

        config.set("undo.history.max.entries", "1");
        buffer.applyUndoHistoryPolicy();

        assertEquals(new UndoHistoryPolicy(1, 1024), manager.policy());
        assertEquals(1, manager.retainedEditCount());
    }

    @Test
    void recoveredContentStartsWithNoUndoHistory() throws Exception {
        FileBuffer buffer = FileBuffer.createScratch("[recovered]", "saved");
        append(buffer.getDocument(), " draft");
        BoundedUndoManager manager = (BoundedUndoManager) buffer.getUndoManager();
        assertTrue(manager.canUndo());

        buffer.setContent("recovered", true);

        assertEquals("recovered", buffer.getContent());
        assertTrue(buffer.isModified());
        assertFalse(manager.canUndo());
        assertFalse(manager.canRedo());
    }

    @Test
    void replacementOfWholeDocumentIsOneUndoStep() throws Exception {
        PlainDocument document = new PlainDocument();
        BoundedUndoManager manager = new BoundedUndoManager(new UndoHistoryPolicy(10, 1024));
        document.insertString(0, "cat cat", null);
        document.addUndoableEditListener(manager);

        manager.beginCompoundEdit();
        try {
            document.replace(0, document.getLength(), "dog dog", null);
        } finally {
            manager.endCompoundEdit();
        }

        assertEquals(1, manager.retainedEditCount());
        manager.undo();
        assertEquals("cat cat", document.getText(0, document.getLength()));
        manager.redo();
        assertEquals("dog dog", document.getText(0, document.getLength()));
    }

    private void append(PlainDocument document, String text) throws Exception {
        document.insertString(document.getLength(), text, null);
    }

    @Test void branchingAndRepeatedEvictionKeepByteAccountingAndUndoValid() throws Exception {
        PlainDocument document = new PlainDocument();
        BoundedUndoManager manager = new BoundedUndoManager(new UndoHistoryPolicy(50, 330));
        document.addUndoableEditListener(manager);
        for (int i = 0; i < 100; i++) append(document, "x");
        assertEquals(5, manager.retainedEditCount());
        assertEquals(330, manager.retainedBytes());
        manager.undo(); manager.undo();
        append(document, "y");
        assertFalse(manager.canRedo());
        assertEquals(4, manager.retainedEditCount());
        assertEquals(264, manager.retainedBytes());
        for (int i = 0; i < 4; i++) manager.undo();
        assertEquals("x".repeat(95), document.getText(0, document.getLength()));
        for (int i = 0; i < 4; i++) manager.redo();
        assertEquals("x".repeat(98) + "y", document.getText(0, document.getLength()));
        manager.discardAllEdits(); assertEquals(0, manager.retainedBytes());
    }

    @Test void compoundCancellationAndPolicyTrimmingKeepAccountingConsistent() throws Exception {
        PlainDocument document = new PlainDocument();
        BoundedUndoManager manager = new BoundedUndoManager(new UndoHistoryPolicy(20, 4096));
        document.addUndoableEditListener(manager);
        append(document, "a");
        manager.beginCompoundEdit(); append(document, "b"); append(document, "c"); manager.cancelCompoundEdit();
        assertEquals("a", document.getText(0, document.getLength())); assertEquals(66, manager.retainedBytes());
        manager.beginCompoundEdit(); append(document, "d"); append(document, "e"); manager.endCompoundEdit();
        assertEquals(198, manager.retainedBytes());
        manager.configure(new UndoHistoryPolicy(1, 4096)); assertEquals(132, manager.retainedBytes());
        manager.undo(); assertEquals("a", document.getText(0, document.getLength()));
        manager.redo(); assertEquals("ade", document.getText(0, document.getLength()));
    }

    @Test void replacementEditsDoNotAccumulateDiscardedByteMetadata() throws Exception {
        var manager = new BoundedUndoManager(new UndoHistoryPolicy(10, 4096));
        var metadata = BoundedUndoManager.class.getDeclaredField("editBytes"); metadata.setAccessible(true);
        for (int i = 0; i < 2000; i++) {
            manager.addEdit(new javax.swing.undo.AbstractUndoableEdit() {
                @Override public boolean replaceEdit(javax.swing.undo.UndoableEdit edit) { return true; }
            });
            assertEquals(1, manager.retainedEditCount()); assertEquals(64, manager.retainedBytes());
            assertEquals(1, ((java.util.Map<?,?>) metadata.get(manager)).size());
        }
        manager.undo(); assertTrue(manager.canRedo()); manager.redo();
    }
}
