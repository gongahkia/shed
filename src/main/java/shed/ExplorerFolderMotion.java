package shed;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;
import javax.swing.JTree;
import javax.swing.tree.TreePath;

/** Adapts folder paths and their visible descendants to the shared row slide. */
final class ExplorerFolderMotion {
    record Change(TreePath path, RowGroupMotion.Change rows, int rowCount) { }

    private final JTree tree;
    private final RowGroupMotion motion;

    ExplorerFolderMotion(JTree tree, Component owner) {
        this.tree = tree;
        motion = new RowGroupMotion(tree, owner);
    }

    Change beforeChange(TreePath path, boolean closing) {
        var folder = tree.getPathBounds(path);
        if (folder == null || tree.getRowHeight() <= 0) {
            stop();
            return null;
        }
        var rows = motion.beforeChange(path, folder, childHeight(path), closing);
        return rows == null ? null : new Change(path, rows, tree.getRowCount());
    }

    void afterChange(Change change) {
        if (change == null) return;
        var folder = tree.getPathBounds(change.path());
        if (folder == null || folder.y + folder.height != change.rows().top()) return;
        int height = childHeight(change.path());
        int rowDelta = (tree.getRowCount() - change.rowCount()) * tree.getRowHeight();
        if (height - change.rows().height() == rowDelta) motion.afterChange(change.rows(), height);
    }

    void stop() { motion.stop(); }

    boolean paint(Graphics graphics, Consumer<Graphics> painter) { return motion.paint(graphics, painter); }

    MouseEvent mouseEvent(MouseEvent event) { return motion.mouseEvent(event); }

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
