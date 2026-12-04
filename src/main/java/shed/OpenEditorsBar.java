package shed;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.*;
import javax.swing.plaf.basic.BasicListUI;

/** A document switcher independent of the editor's pane layout. All opens are retained. */
final class OpenEditorsBar extends JPanel {
    private record Entry(DocumentWorkspace.Id id, String label, String path, boolean dirty) { }
    private final Texteditor editor;
    private final DocumentWorkspace documents;
    private final DefaultListModel<Entry> model = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(model) {
        @Override public void updateUI() { setUI(new TabStripUI()); }

        @Override public boolean getScrollableTracksViewportWidth() { return false; }

        @Override public String getToolTipText(java.awt.event.MouseEvent event) {
            int index = locationToIndex(event.getPoint());
            if (index < 0) return null;
            Entry entry = model.get(index);
            return "File: " + entry.path() + (entry.dirty() ? " · Unsaved changes" : "");
        }

        @Override protected void processMouseEvent(java.awt.event.MouseEvent event){
            if(javax.swing.SwingUtilities.isLeftMouseButton(event)){
                int index=locationToIndex(event.getPoint());var bounds=index<0?null:getCellBounds(index,index);
                if(closeHit(bounds,event.getPoint(),controlHeight())){
                    if(event.getID()==java.awt.event.MouseEvent.MOUSE_PRESSED)closeEntry(model.get(index));event.consume();return;
                }
            }
            super.processMouseEvent(event);
        }
    };
    private final JScrollPane scroll;
    private List<Entry> entries = List.of();
    private boolean refreshing;

    OpenEditorsBar(Texteditor editor) {
        super(new BorderLayout(4, 0));
        this.editor = editor;
        this.documents = editor.documents;
        setBorder(BorderFactory.createEmptyBorder());
        list.setVisibleRowCount(1);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setToolTipText("");
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override protected void paintComponent(java.awt.Graphics graphics){
                super.paintComponent(graphics);var icon=WorkbenchIcons.CLOSE;
                icon.paintIcon(this,graphics,getWidth()-controlHeight()+(controlHeight()-icon.getIconWidth())/2,(getHeight()-icon.getIconHeight())/2);
            }
            @Override public java.awt.Component getListCellRendererComponent(JList<?> source, Object value, int index, boolean selected, boolean focused) {
                super.getListCellRendererComponent(source, value, index, selected, focused);
                putClientProperty("html.disable", true);
                if (value instanceof Entry entry) {
                    setText((entry.dirty() ? "● " : "") + entry.label());
                    getAccessibleContext().setAccessibleName(entry.label() + (entry.dirty() ? ", unsaved changes" : "") + ", " + entry.path());
                }
                var config = editor.configManager;
                setBackground(selected ? config.getNormalColor() : config.getStatusBarBackground());
                setForeground(selected ? config.getEditorForeground() : config.getMutedForegroundColor());
                int zoomLine = UiZoom.scale(2, config.getUiZoom());
                Color edge = selected ? config.getFocusColor() : config.getSubtleBorderColor();
                setBorder(BorderFactory.createCompoundBorder(
                    focused ? BorderFactory.createLineBorder(config.getFocusColor(), zoomLine)
                        : BorderFactory.createMatteBorder(0, 0, selected ? zoomLine : 1, 0, edge),
                    BorderFactory.createEmptyBorder(0, UiZoom.scale(config.getUiDensity().tabHorizontal, config.getUiZoom()),
                        0, controlHeight())));
                return this;
            }
        });
        scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getHorizontalScrollBar().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentShown(java.awt.event.ComponentEvent event) { revalidate(); }
            @Override public void componentHidden(java.awt.event.ComponentEvent event) { revalidate(); }
        });
        list.setName("workbench.openEditors");add(scroll);
        list.addListSelectionListener(event -> {
            if (refreshing || event.getValueIsAdjusting()) return;
            Entry entry = list.getSelectedValue();
            if (entry != null && (documents.activeDocument() == null || !entry.id().equals(documents.activeDocument().id()))) {
                boolean keepNavigationFocus = list.isFocusOwner();
                documents.activate(entry.id());
                if (keepNavigationFocus) list.requestFocusInWindow();
            }
        });
        bind(KeyEvent.VK_ENTER, "edit", () -> focusSurface());
        bind(KeyEvent.VK_DELETE, "close", this::closeSelected);
        bind(KeyEvent.VK_LEFT, "previous", () -> select(list.getSelectedIndex() - 1));
        bind(KeyEvent.VK_RIGHT, "next", () -> select(list.getSelectedIndex() + 1));
        bind(KeyEvent.VK_HOME, "first", () -> select(0));
        bind(KeyEvent.VK_END, "last", () -> select(model.size() - 1));
        KeyboardFocusSupport.installEscape(this, () -> focusSurface());
        AccessibilitySupport.describe(list, "Open editors", "Left and Right switch documents in the active pane. Enter returns to editing. Delete closes with confirmation for unsaved changes.");
        refreshAppearance();
    }

    private void bind(int key, String name, Runnable action) {
        list.getInputMap().put(KeyStroke.getKeyStroke(key, 0), name);
        list.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { action.run(); }
        });
    }

    private void select(int index) {
        if (index < 0 || index >= model.size()) return;
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
    }

    void refreshAppearance() {
        if (editor.stagedStartupPending) {
            // Selection/layout can ask the renderer for metrics before prepareStagedWindow.
            // Keep that first document switch independent of system-font discovery.
            list.setFont(editor.stagedStartupFont.deriveFont((float) list.getFont().getSize()));
        } else {
            list.setFont(editor.resolveUiFont());
        }
        refreshDensity();
        setBackground(editor.configManager.getStatusBarBackground());
        list.setBackground(editor.configManager.getStatusBarBackground());
        scroll.getViewport().setBackground(editor.configManager.getStatusBarBackground());
        list.setForeground(editor.configManager.getStatusBarForeground());
        list.setSelectionBackground(editor.configManager.getSelectionColor());
        list.setSelectionForeground(editor.configManager.getSelectionTextColor());
        setVisible(!editor.goyoModeEnabled && editor.configManager.getOpenEditorsVisible());
        refresh();
    }

    @Override public Dimension getPreferredSize() {
        int height = controlHeight();
        // Reserve scrolling space only when documents overflow the strip.
        if (scroll != null && scroll.getHorizontalScrollBar().isVisible()) height += UiZoom.scale(10, editor.configManager.getUiZoom());
        return new Dimension(200, height);
    }

    void refresh() {
        if (!isVisible()) return;
        List<Entry> next = new ArrayList<>();
        List<DocumentWorkspace.Document> snapshot = documents.documents();
        var labels = DocumentLabels.forDocuments(snapshot);
        for (int index = 0; index < snapshot.size(); index++) {
            var document = snapshot.get(index);
            String name = labels.get(document.id());
            String path = document.path() == null || document.path().isBlank() ? name : document.path();
            next.add(new Entry(document.id(), name, path, document.modified()));
        }
        refreshing = true;
        try {
            if (!entries.equals(next)) { entries = List.copyOf(next); model.clear(); model.addAll(entries); }
            int selected = -1;
            var active = documents.activeDocument();
            for (int index = 0; index < entries.size(); index++) if (active != null && entries.get(index).id().equals(active.id())) selected = index;
            if (list.getSelectedIndex() != selected) { list.setSelectedIndex(selected); if (selected >= 0) list.ensureIndexIsVisible(selected); }
        } finally { refreshing = false; }
    }

    void focusEditors() { setVisible(true); refresh(); list.requestFocusInWindow(); }

    private int controlHeight() {
        return editor.configManager.getUiDensity().controlHeight(list.getFontMetrics(list.getFont()), editor.configManager.getUiZoom());
    }

    void refreshDensity() {
        list.setFixedCellHeight(controlHeight());
        ((TabStripUI) list.getUI()).invalidateWidths();
        revalidate(); repaint();
    }

    /** One horizontal run with each cell sized to its label. The list still owns selection and accessibility. */
    private final class TabStripUI extends BasicListUI {
        private int[] offsets = {0};

        void invalidateWidths() {
            updateLayoutStateNeeded |= fixedCellWidthChanged;
            list.revalidate();
        }

        @Override protected void updateLayoutState() {
            var config = editor.configManager;
            var density = config.getUiDensity();
            double zoom = config.getUiZoom();
            int padding = UiZoom.scale(density.tabHorizontal, zoom) + controlHeight() + 4;
            int maxWidth = UiZoom.scale(density.editorTabWidth, zoom);
            var metrics = list.getFontMetrics(list.getFont());
            offsets = new int[model.size() + 1];
            for (int i = 0; i < model.size(); i++) {
                int width = metrics.stringWidth("● " + model.get(i).label()) + padding;
                offsets[i + 1] = offsets[i] + Math.min(maxWidth, width);
            }
        }

        @Override public Dimension getPreferredSize(JComponent component) {
            maybeUpdateLayoutState();
            return new Dimension(offsets[offsets.length - 1], controlHeight());
        }

        @Override public int locationToIndex(JList<?> source, Point point) {
            maybeUpdateLayoutState();
            if (point.x < 0 || point.x >= offsets[offsets.length - 1] || point.y < 0 || point.y >= controlHeight()) return -1;
            return indexAt(point.x);
        }

        private int indexAt(int x) {
            int index = Arrays.binarySearch(offsets, x);
            return index < 0 ? -index - 2 : index;
        }

        @Override public Point indexToLocation(JList<?> source, int index) {
            Rectangle bounds = getCellBounds(source, index, index);
            return bounds == null ? null : bounds.getLocation();
        }

        @Override public Rectangle getCellBounds(JList<?> source, int first, int last) {
            maybeUpdateLayoutState();
            int start = Math.min(first, last), end = Math.max(first, last) + 1;
            if (start < 0 || end >= offsets.length) return null;
            return new Rectangle(offsets[start], 0, offsets[end] - offsets[start], controlHeight());
        }

        @Override public void paint(Graphics graphics, JComponent component) {
            maybeUpdateLayoutState();
            Rectangle clip = graphics.getClipBounds();
            int height = controlHeight();
            int left = clip == null ? 0 : Math.max(0, clip.x);
            int right = clip == null ? component.getWidth() : clip.x + clip.width;
            graphics.setColor(editor.configManager.getSubtleBorderColor());
            graphics.drawLine(left, height - 1, right, height - 1);
            for (int i = indexAt(left); i < model.size() && offsets[i] < right; i++) {
                Component cell = OpenEditorsBar.this.list.getCellRenderer().getListCellRendererComponent(
                    OpenEditorsBar.this.list, model.get(i), i, list.isSelectedIndex(i),
                    list.hasFocus() && list.getLeadSelectionIndex() == i);
                rendererPane.paintComponent(graphics, cell, component, offsets[i], 0, offsets[i + 1] - offsets[i], height, true);
            }
        }
    }

    void closeSelected() {
        Entry selected = list.getSelectedValue();
        closeEntry(selected);
    }

    static boolean closeHit(java.awt.Rectangle cell,java.awt.Point point,int width){return cell!=null&&cell.contains(point)&&point.x>=cell.x+cell.width-Math.min(cell.width,width);}

    private void closeEntry(Entry selected){
        if (selected == null) return;
        var current = documents.documents().stream().filter(document -> document.id().equals(selected.id()))
            .findFirst().orElse(null);
        if (current == null) return;
        boolean discard = !current.modified() || DocumentLifecycle.discardConfirmed(
            editor.confirmDiscardChanges("Discard unsaved changes to " + current.name() + " and close it?"));
        closeDocument(selected.id(), discard);
    }

    // Keeps the close decision explicit, including in noninteractive lifecycle tests.
    boolean closeDocument(DocumentWorkspace.Id id, boolean discard) {
        var active=documents.activeDocument();
        boolean closed = documents.close(id, discard);
        if(closed&&active!=null&&!active.id().equals(id))documents.activate(active.id());
        if (closed) { refresh(); focusSurface(); }
        return closed;
    }

    private void focusSurface() {
        EditorSurface surface = documents.activeSurface();
        if (surface != null) surface.focus();
    }
}
