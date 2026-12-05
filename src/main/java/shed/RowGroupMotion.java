package shed;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import javax.swing.JComponent;

/** Reveals or tucks away a contiguous group of rows as surrounding rows slide. */
final class RowGroupMotion {
    private static final int DURATION_MS = 135;
    private static final int MAX_CAPTURE_PIXELS = 1_000_000;

    record Change(Object group, Rectangle viewport, int top, int height, int visibleHeight,
                  BufferedImage closingRows) { }

    private final JComponent surface;
    private final UiTransition transition;
    private Change active;
    private int visibleHeight;
    private int finalHeight;

    RowGroupMotion(JComponent surface, Component owner) {
        this.surface = surface;
        transition = new UiTransition(surface, owner);
    }

    Change beforeChange(Object group, Rectangle anchor, int height, boolean closing) {
        Rectangle viewport = surface.getVisibleRect();
        int displayed = active != null && active.group().equals(group) ? visibleHeight : -1;
        stop();
        if (!surface.isShowing() || !UiMotion.enabled(surface) || anchor == null || !anchor.intersects(viewport)) return null;

        int top = anchor.y + anchor.height;
        BufferedImage rows = closing && height > 0 ? captureRows(viewport, top, height) : null;
        if (closing && rows == null) return null;
        return new Change(group, viewport, top, height, displayed < 0 ? Math.min(height, viewport.height) : displayed, rows);
    }

    void afterChange(Change change, int height) {
        if (change == null || height == change.height()) return;

        active = change;
        finalHeight = height;
        int from = change.visibleHeight();
        // Offscreen rows should not consume most of the visible transition.
        int to = Math.min(height, surface.getVisibleRect().height);
        transition.start(DURATION_MS, progress -> {
            visibleHeight = (int) Math.round(from + (to - from) * progress);
            if (progress == 1) active = null;
            surface.repaint(surface.getVisibleRect());
        });
    }

    void stop() {
        transition.stop();
        if (active != null) surface.repaint(surface.getVisibleRect());
        active = null;
    }

    int modelY(int y) {
        Change change = active;
        if (change == null || y < change.top() || !UiMotion.enabled(surface)) return y;
        if (y >= change.top() + visibleHeight) return y + finalHeight - visibleHeight;
        return finalHeight == 0 ? -1 : y;
    }

    MouseEvent mouseEvent(MouseEvent event) {
        if (event.getID() < MouseEvent.MOUSE_CLICKED || event.getID() > MouseEvent.MOUSE_RELEASED) return event;
        int y = modelY(event.getY());
        if (y == event.getY()) return event;
        if (y < 0) return null;
        return new MouseEvent(surface, event.getID(), event.getWhen(), event.getModifiersEx(),
            event.getX(), y, event.getXOnScreen(), event.getYOnScreen(), event.getClickCount(),
            event.isPopupTrigger(), event.getButton());
    }

    boolean paint(Graphics graphics, Consumer<Graphics> painter) {
        Change change = active;
        if (change == null || !UiMotion.enabled(surface)) return false;
        Rectangle viewport = surface.getVisibleRect();
        int top = change.top();
        int bottom = viewport.y + viewport.height;
        int edge = top + visibleHeight;
        paintBand(graphics, viewport, viewport.y, top, 0, painter);
        if (finalHeight > 0) {
            paintBand(graphics, viewport, top, edge, 0, painter);
        } else if (change.closingRows() != null) {
            Rectangle captured = change.viewport();
            paintBand(graphics, viewport, top, edge, 0, rows -> {
                rows.setColor(surface.getBackground());
                rows.fillRect(viewport.x, top, viewport.width, visibleHeight);
                rows.drawImage(change.closingRows(), captured.x, top, captured.width,
                    Math.min(change.height(), captured.y + captured.height - top), null);
            });
        }
        paintBand(graphics, viewport, edge, bottom, visibleHeight - finalHeight, painter);
        return true;
    }

    private static void paintBand(Graphics graphics, Rectangle viewport, int top, int bottom, int offset,
                                  Consumer<Graphics> painter) {
        if (bottom <= top) return;
        Graphics band = graphics.create();
        try {
            band.clipRect(viewport.x, top, viewport.width, bottom - top);
            band.translate(0, offset);
            painter.accept(band);
        } finally {
            band.dispose();
        }
    }

    private BufferedImage captureRows(Rectangle viewport, int top, int height) {
        int visible = Math.min(height, viewport.y + viewport.height - top);
        if (visible <= 0 || viewport.width <= 0) return null;
        var configuration = surface.getGraphicsConfiguration();
        var scale = configuration == null ? null : configuration.getDefaultTransform();
        int width = (int) Math.ceil(viewport.width * (scale == null ? 1 : scale.getScaleX()));
        int pixelsHigh = (int) Math.ceil(visible * (scale == null ? 1 : scale.getScaleY()));
        if ((long) width * pixelsHigh > MAX_CAPTURE_PIXELS) {
            double factor = Math.sqrt((double) MAX_CAPTURE_PIXELS / ((long) width * pixelsHigh));
            width = Math.max(1, (int) (width * factor));
            pixelsHigh = Math.max(1, (int) (pixelsHigh * factor));
        }
        var image = new BufferedImage(width, pixelsHigh, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.scale((double) width / viewport.width, (double) pixelsHigh / visible);
            graphics.translate(-viewport.x, -top);
            graphics.setClip(viewport.x, top, viewport.width, visible);
            surface.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
