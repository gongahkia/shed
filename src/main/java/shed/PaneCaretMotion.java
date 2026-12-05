package shed;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Carries the existing caret motion across the gap between editor viewports. */
final class PaneCaretMotion extends JComponent {
    private final Texteditor editor;
    private final JLayeredPane layer;
    private final CaretMotion motion = new CaretMotion();
    private final Timer frames = new Timer(16, event -> advance());
    private JTextArea destination;
    private BlockCaret caret;
    private Rectangle endpoint;

    PaneCaretMotion(Texteditor editor) {
        this.editor = editor;
        layer = editor.getLayeredPane();
    }

    void transfer(EditorPane from, EditorPane to) {
        Rectangle start = from != null && from.getTextArea() == destination && motion.moving()
            ? motion.bounds() : bounds(from);
        finish();
        if (start == null || bounds(to) == null) return;
        destination = to.getTextArea();
        caret = (BlockCaret) destination.getCaret();
        motion.snap(start);
        caret.setMovingBetweenPanes(true);
        setBounds(0, 0, layer.getWidth(), layer.getHeight());
        layer.add(this, JLayeredPane.DRAG_LAYER);
        frames.start();
    }

    private Rectangle bounds(EditorPane pane) {
        if (pane == null || pane.getTerminalPane() != null || pane.getAlternateComponent() != null
            || !(pane.getTextArea().getCaret() instanceof BlockCaret block)) return null;
        Rectangle bounds = block.visibleMotionBounds();
        return bounds == null ? null : SwingUtilities.convertRectangle(pane.getTextArea(), bounds, layer);
    }

    private void advance() {
        EditorPane active = editor.getActivePane();
        Rectangle target = active != null && active.getTextArea() == destination && destination.getCaret() == caret
            && editor.isActive() && isShowing() ? bounds(active) : null;
        if (target == null || endpoint != null && !target.equals(endpoint)) {
            finish();
            return;
        }
        long now = System.nanoTime();
        Rectangle previous = motion.bounds();
        if (endpoint == null) {
            // Let focus and the destination viewport settle after pane activation.
            endpoint = target;
            motion.moveTo(endpoint, now);
        }
        motion.advance(now);
        if (!motion.moving()) { finish(); return; }
        repaint(previous.union(motion.bounds()));
    }

    private void finish() {
        if (caret == null) return;
        frames.stop();
        layer.remove(this);
        Rectangle dirty = motion.bounds();
        layer.repaint(dirty.x, dirty.y, dirty.width, dirty.height);
        caret.setMovingBetweenPanes(false);
        caret = null;
        destination = null;
        endpoint = null;
    }

    @Override public boolean contains(int x, int y) { return false; }

    @Override protected void paintComponent(Graphics graphics) {
        if (destination == null || !motion.moving()) return;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color color = destination.getCaretColor();
            g.setColor(color == null ? destination.getForeground() : color);
            g.fill(motion.shape());
        } finally {
            g.dispose();
        }
    }
}
