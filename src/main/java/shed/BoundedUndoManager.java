package shed;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.event.DocumentEvent;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import javax.swing.undo.CompoundEdit;

final class BoundedUndoManager extends UndoManager {
    record HistoryEntry(int number, String edit, String position) { }
    private static final long EDIT_OVERHEAD_BYTES = 64L;
    private final Map<UndoableEdit, Long> editBytes = new IdentityHashMap<>();
    private long maxBytes = UndoHistoryPolicy.DEFAULT_MAX_BYTES;
    private SizedCompoundEdit pendingCompound;

    BoundedUndoManager(UndoHistoryPolicy policy) {
        configure(policy);
    }

    synchronized void configure(UndoHistoryPolicy policy) {
        maxBytes = policy.maxBytes();
        setLimit(policy.maxEntries());
        trimToLimits();
    }

    synchronized UndoHistoryPolicy policy() {
        return new UndoHistoryPolicy(getLimit(), maxBytes);
    }

    synchronized int retainedEditCount() {
        return edits.size();
    }

    synchronized long retainedBytes() {
        return totalBytes();
    }

    synchronized List<HistoryEntry> recentHistory(int limit) {
        var undo = editToBeUndone();
        var redo = editToBeRedone();
        var history = new ArrayList<HistoryEntry>();
        for (int index = edits.size() - 1; index >= Math.max(0, edits.size() - limit); index--) {
            var edit = edits.get(index);
            String name = edit.getPresentationName();
            if (name.isBlank()) name = edit instanceof CompoundEdit ? "Grouped edit" : "Edit";
            String position = edit == undo ? "Next undo" : edit == redo ? "Next redo" : "";
            history.add(new HistoryEntry(index + 1, name, position));
        }
        return List.copyOf(history);
    }

    synchronized void beginCompoundEdit() {
        if (pendingCompound != null) throw new IllegalStateException("Compound edit already active");
        pendingCompound = new SizedCompoundEdit();
    }

    synchronized void endCompoundEdit() {
        SizedCompoundEdit completed = pendingCompound;
        if (completed == null) throw new IllegalStateException("No compound edit active");
        pendingCompound = null;
        completed.end();
        if (completed.editCount > 0) addEdit(completed);
    }

    synchronized void cancelCompoundEdit() {
        SizedCompoundEdit cancelled = pendingCompound;
        if (cancelled == null) throw new IllegalStateException("No compound edit active");
        pendingCompound = null;
        cancelled.end();
        try { if (cancelled.canUndo()) cancelled.undo(); }
        finally { cancelled.die(); }
    }

    @Override
    public synchronized boolean addEdit(UndoableEdit edit) {
        if (pendingCompound != null) {
            pendingCompound.addEdit(edit);
            pendingCompound.editCount++;
            pendingCompound.estimatedBytes += estimateBytes(edit);
            return true;
        }
        long estimatedBytes = estimateBytes(edit);
        boolean accepted = super.addEdit(edit);
        if (accepted && edits.contains(edit)) {
            editBytes.put(edit, estimatedBytes);
        }
        if (editBytes.size() > edits.size()) retainByteMetadata();
        trimToLimits();
        return accepted;
    }

    @Override
    public synchronized void discardAllEdits() {
        super.discardAllEdits();
        editBytes.clear();
        pendingCompound = null;
    }

    @Override
    protected synchronized void trimForLimit() {
        trimToLimits();
    }

    @Override
    protected synchronized void trimEdits(int from, int to) {
        if (from > to) return;
        UndoableEdit[] removed = new UndoableEdit[to - from + 1];
        for (int i = from; i <= to; i++) removed[i - from] = edits.elementAt(i);
        super.trimEdits(from, to);
        for (UndoableEdit edit : removed) {
            if (!edits.contains(edit)) editBytes.remove(edit);
        }
        if (editBytes.size() > edits.size()) retainByteMetadata();
    }

    private void retainByteMetadata() {
        Map<UndoableEdit, Long> retained = new IdentityHashMap<>();
        for (UndoableEdit edit : edits) {
            Long bytes = editBytes.get(edit);
            if (bytes != null) retained.put(edit, bytes);
        }
        editBytes.clear();
        editBytes.putAll(retained);
    }

    private void trimToLimits() {
        while (edits.size() > getLimit()) {
            trimEdits(0, 0);
        }
        while (totalBytes() > maxBytes && !edits.isEmpty()) {
            trimEdits(0, 0);
        }
    }

    private long totalBytes() {
        long total = 0L;
        for (UndoableEdit edit : edits) {
            total = Math.addExact(total, editBytes.getOrDefault(edit, estimateBytes(edit)));
        }
        return total;
    }

    private long estimateBytes(UndoableEdit edit) {
        if (edit instanceof SizedCompoundEdit compound) return compound.estimatedBytes;
        if (edit instanceof DocumentEvent event) {
            return Math.addExact(EDIT_OVERHEAD_BYTES, Math.multiplyExact(event.getLength(), 2L));
        }
        return EDIT_OVERHEAD_BYTES;
    }

    private static final class SizedCompoundEdit extends CompoundEdit {
        private int editCount;
        private long estimatedBytes;
    }
}
