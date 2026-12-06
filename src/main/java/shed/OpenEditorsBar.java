package shed;

import java.awt.Font;
import java.awt.FontMetrics;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** A shared document switcher. All opens are retained across editor panes. */
final class OpenEditorsBar extends WorkbenchTabStrip<DocumentWorkspace.Id> {
    private final Texteditor editor;
    private final DocumentWorkspace documents;

    OpenEditorsBar(Texteditor editor) {
        super(editor.configManager, "workbench.openEditors", "Open editors",
            "Drag tabs to reorder them. Left and Right switch documents in the active pane. Enter returns to editing. Delete closes with confirmation for unsaved changes.");
        this.editor = editor;
        this.documents = editor.documents;
        refreshAppearance();
    }

    void refreshAppearance() {
        // The first document switch is independent of system-font discovery.
        Font font = editor.stagedStartupPending ? editor.stagedStartupFont.deriveFont((float) tabFont().getSize())
            : editor.resolveUiFont();
        applyTabAppearance(font);
        boolean visible = !editor.goyoModeEnabled && editor.configManager.getOpenEditorsVisible();
        if (!visible) cancelDrag();
        setVisible(visible);
        refresh();
    }

    void refresh() {
        if (!isVisible()) return;
        Set<DocumentWorkspace.Id> shared = sharedDocuments();
        var entries = new ArrayList<Entry<DocumentWorkspace.Id>>();
        var snapshot = documents.documents();
        var labels = DocumentLabels.forDocuments(snapshot);
        for (var document : snapshot) {
            String name = labels.get(document.id());
            String path = document.path() == null || document.path().isBlank() ? name : document.path();
            entries.add(new Entry<>(document.id(), name, path, document.modified(), shared.contains(document.id())));
        }
        var active = documents.activeDocument();
        updateTabs(entries, active == null ? null : active.id(), "Pane " + (editor.activePaneIndex + 1),
            shared.isEmpty() ? 0 : measurePaneLabel(), !editor.stagedStartupPending);
    }

    private Set<DocumentWorkspace.Id> sharedDocuments() {
        if (editor.editorPanes.size() < 2) return Set.of();
        Set<DocumentWorkspace.Id> visible = new HashSet<>();
        Set<DocumentWorkspace.Id> shared = new HashSet<>();
        for (EditorPane pane : editor.editorPanes) {
            if (pane.isDisposed() || pane.isHiddenByFocusMode() || pane.getBuffer() == null) continue;
            DocumentWorkspace.Id id = editor.documentStore.id(pane.getBuffer());
            if (!visible.add(id)) shared.add(id);
        }
        return shared;
    }

    private int measurePaneLabel() {
        FontMetrics metrics = tabMetrics();
        int digitWidth = 0;
        for (char digit = '0'; digit <= '9'; digit++) digitWidth = Math.max(digitWidth, metrics.charWidth(digit));
        return metrics.stringWidth("Pane ") + digitWidth * Integer.toString(editor.editorPanes.size()).length() + 2 * paneLabelPadding();
    }

    void focusEditors() { setVisible(true); refresh(); focusTabs(); }

    @Override protected void activateTab(DocumentWorkspace.Id id) {
        var current = documents.activeDocument();
        if (current == null || !id.equals(current.id())) documents.activate(id);
    }

    @Override protected void moveTab(DocumentWorkspace.Id id, int index) {
        if (documents.move(id, index)) refresh();
    }

    @Override protected String tabTooltip(Entry<DocumentWorkspace.Id> entry) {
        return "File: " + entry.location() + (entry.dirty() ? " · Unsaved changes" : "");
    }

    @Override protected void closeTab(DocumentWorkspace.Id id) {
        var current = documents.documents().stream().filter(document -> document.id().equals(id))
            .findFirst().orElse(null);
        if (current == null) return;
        if (editor.shouldReplaceSingleUntitledBuffer()) {
            editor.handleQuit(false);
            return;
        }
        boolean discard = !current.modified() || DocumentLifecycle.discardConfirmed(
            editor.confirmDiscardChanges("Discard unsaved changes to " + current.name() + " and close it?"));
        closeDocument(id, discard);
    }

    // Keeps the close decision explicit, including in noninteractive lifecycle tests.
    boolean closeDocument(DocumentWorkspace.Id id, boolean discard) {
        var active=documents.activeDocument();
        boolean closed = documents.close(id, discard);
        if(closed&&active!=null&&!active.id().equals(id))documents.activate(active.id());
        if (closed) { refresh(); focusContent(); }
        return closed;
    }

    @Override protected void focusContent() {
        EditorSurface surface = documents.activeSurface();
        if (surface != null) surface.focus();
    }
}
