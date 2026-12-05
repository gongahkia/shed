package shed;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import javax.swing.JTree;
import javax.swing.tree.TreePath;

/** Slides the rows around a folder while Swing owns expansion and the tree model. */
final class ExplorerFolderMotion {
    private static final int DURATION_MS = 135;
    private static final int MAX_CAPTURE_PIXELS = 1_000_000;

    record Change(TreePath path, Rectangle viewport, int top, int height, int visibleHeight,
                  int rowCount, BufferedImage closingRows) { }

    private final JTree tree;
    private final UiTransition transition;
    private Change active;
    private int visibleHeight;
    private int finalHeight;

    ExplorerFolderMotion(JTree tree, Component owner) {
        this.tree = tree;
        transition = new UiTransition(tree, owner);
    }

    Change beforeChange(TreePath path, boolean closing) {
        Rectangle viewport = tree.getVisibleRect();
        Rectangle folder = tree.getPathBounds(path);
        int displayed = active != null && active.path().equals(path)
            ? visibleHeight : -1;
        stop();
        if (!tree.isShowing() || !UiMotion.enabled(tree) || tree.getRowHeight() <= 0
                || folder == null || !folder.intersects(viewport)) return null;

        int top = folder.y + folder.height;
        int height = childHeight(path);
        BufferedImage rows = closing && height > 0 ? captureRows(viewport, top, height) : null;
        if (closing && rows == null) return null;
        return new Change(path, viewport, top, height, displayed < 0 ? Math.min(height, viewport.height) : displayed,
            tree.getRowCount(), rows);
    }

    void afterChange(Change change) {
        if (change == null) return;
        Rectangle folder = tree.getPathBounds(change.path());
        if (folder == null || folder.y + folder.height != change.top()) return;
        int height = childHeight(change.path());
        int rowDelta = (tree.getRowCount() - change.rowCount()) * tree.getRowHeight();
        if (height == change.height() || height - change.height() != rowDelta) return;

        active = change;
        finalHeight = height;
        int from = change.visibleHeight();
        // Offscreen descendants should not consume most of the visible transition.
        int to = Math.min(height, tree.getVisibleRect().height);
        transition.start(DURATION_MS, progress -> {
            visibleHeight = (int) Math.round(from + (to - from) * progress);
            if (progress == 1) active = null;
            tree.repaint(tree.getVisibleRect());
        });
    }

    void stop() {
        transition.stop();
        if (active != null) tree.repaint(tree.getVisibleRect());
        active = null;
    }

    int treeY(int y) {
        Change change = active;
        if (change == null || y < change.top() || !UiMotion.enabled(tree)) return y;
        if (y >= change.top() + visibleHeight) return y + finalHeight - visibleHeight;
        return finalHeight == 0 ? -1 : y;
    }

    boolean paint(Graphics graphics, Consumer<Graphics> paintTree) {
        Change change = active;
        if (change == null || !UiMotion.enabled(tree)) return false;
        Rectangle viewport = tree.getVisibleRect();
        int top = change.top();
        int bottom = viewport.y + viewport.height;
        int edge = top + visibleHeight;
        paintBand(graphics, viewport, viewport.y, top, 0, paintTree);
        if (finalHeight > 0) {
            paintBand(graphics, viewport, top, edge, 0, paintTree);
        } else if (change.closingRows() != null) {
            Rectangle captured = change.viewport();
            paintBand(graphics, viewport, top, edge, 0, rows -> {
                rows.setColor(tree.getBackground());
                rows.fillRect(viewport.x, top, viewport.width, visibleHeight);
                rows.drawImage(change.closingRows(), captured.x, top, captured.width,
                    Math.min(change.height(), captured.y + captured.height - top), null);
            });
        }
        paintBand(graphics, viewport, edge, bottom, visibleHeight - finalHeight, paintTree);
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
        var configuration = tree.getGraphicsConfiguration();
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
            tree.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private int childHeight(TreePath path) {
        int row = tree.getRowForPath(path);
        int low = row + 1;
        int high = tree.getRowCount();
        // Visible descendants are the contiguous rows immediately after their folder.
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (path.isDescendant(tree.getPathForRow(middle))) low = middle + 1;
            else high = middle;
        }
        return (low - row - 1) * tree.getRowHeight();
    }
}
