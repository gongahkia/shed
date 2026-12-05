package shed;

import java.awt.Dimension;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JSplitPane;
import javax.swing.Timer;

/** Owns Explorer presentation independently of document tabs and editor splits. */
final class FileExplorerSidebar extends JSplitPane {
    private static final long REVEAL_NS = 130_000_000;
    private JComponent explorer, outline;
    private boolean outlineOpen;
    private final JSplitPane sections = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
    private boolean open, focusMode, updating;
    private int width, divider;
    private Timer reveal;
    private boolean closingExplorer;
    private boolean slidingExplorer;
    private float opacity = 1f;

    FileExplorerSidebar(JComponent content, int width, int divider) {
        super(HORIZONTAL_SPLIT, null, content);
        setName("workbench.explorerSidebar");
        this.width = width;
        this.divider = divider;
        setResizeWeight(0);
        setContinuousLayout(true);
        setBorder(BorderFactory.createEmptyBorder());
        setDividerSize(0);
        addPropertyChangeListener(DIVIDER_LOCATION_PROPERTY, event -> {
            if (!updating && showingExplorer() && getDividerLocation() > 0) {
                this.width = getDividerLocation();
                if (slidingExplorer) stopReveal();
            }
        });
    }

    void explorer(JComponent next) {
        if (explorer == next) return;
        stopReveal();
        explorer = next;
        if (next != null) next.setMinimumSize(new Dimension(100, 0));
        sync();
    }
    void outline(JComponent component, boolean visible) { stopReveal(); outline=component; outlineOpen=visible; sections.setResizeWeight(.65); sections.setBorder(BorderFactory.createEmptyBorder()); sections.setContinuousLayout(true); sync(); }
    boolean showingOutline() { return outlineOpen && outline != null && !focusMode; }
    void open(boolean value) { open(value, false); }

    void open(boolean value, boolean animate) {
        if (open == value) return;
        boolean fade = animate && isShowing() && explorer instanceof FileTreePanel && !focusMode && UiMotion.enabled(this);
        int initialWidth = getLeftComponent() == null ? 0 : Math.max(0, getDividerLocation());
        open = value;
        if (!fade) {
            stopReveal();
            sync();
            return;
        }
        float from = reveal != null && reveal.isRunning() ? opacity : value ? 0.35f : 1f;
        float to = value ? 1f : 0f;
        if (reveal != null) reveal.stop();
        slidingExplorer = canSlide();
        closingExplorer = !value;
        setOpacity(from);
        sync();
        int targetWidth = value ? width : 0;
        if (slidingExplorer) moveDivider(initialWidth);
        long started = System.nanoTime();
        reveal = new Timer(16, event -> {
            float elapsed = Math.min(1f, (System.nanoTime() - started) / (float) REVEAL_NS);
            if (elapsed >= 1f || !UiMotion.enabled(this) || !isShowing()) {
                stopReveal();
                sync();
                return;
            }
            float remaining = 1f - elapsed;
            setOpacity(to + (from - to) * remaining * remaining);
            if (slidingExplorer) moveDivider(Math.round(targetWidth + (initialWidth - targetWidth) * remaining * remaining));
        });
        reveal.start();
    }

    private boolean canSlide() {
        Texteditor owner = UiDensity.owner(this);
        // Wrapped editors keep their viewport stable while the sidebar fades.
        return !showingOutline() && owner != null
            && owner.editorPanes.stream().noneMatch(pane -> pane.getTextArea().getLineWrap());
    }

    private void moveDivider(int location) {
        updating = true;
        try { setDividerLocation(location); }
        finally { updating = false; }
    }

    private void setOpacity(float value) {
        opacity = value;
        if (explorer instanceof FileTreePanel tree) tree.setContentOpacity(value);
    }

    private void stopReveal() {
        if (reveal != null) {
            reveal.stop();
            reveal = null;
        }
        closingExplorer = false;
        if (slidingExplorer && open) moveDivider(width);
        slidingExplorer = false;
        setOpacity(1f);
    }

    @Override public void removeNotify() {
        if (reveal != null) {
            stopReveal();
            sync();
        }
        super.removeNotify();
    }

    boolean isOpen() { return open && explorer != null; }
    void focusMode(boolean value) { if (focusMode != value) { stopReveal(); focusMode = value; sync(); } }
    boolean showingExplorer() { return isOpen() && !focusMode; }
    void dividerSize(int value) { divider = value; sync(); }

    private void sync() {
        updating = true;
        try {
            JComponent next;
            boolean showTree = showingExplorer() || closingExplorer;
            if (showTree && showingOutline()) { sections.setTopComponent(explorer); sections.setBottomComponent(outline); next=sections; }
            else { sections.setTopComponent(null); sections.setBottomComponent(null); next=showTree?explorer:showingOutline()?outline:null; }
            boolean changed = getLeftComponent() != next;
            if (changed) setLeftComponent(next);
            setDividerSize(next == null ? 0 : divider);
            if (next != null && changed) setDividerLocation(width);
            revalidate(); repaint();
        } finally { updating = false; }
    }
}
