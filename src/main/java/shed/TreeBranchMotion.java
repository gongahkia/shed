package shed;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;
import javax.swing.JTree;
import javax.swing.tree.TreePath;

/** Adapts tree paths and their visible descendants to the shared row slide. */
final class TreeBranchMotion {
    record Change(TreePath path, RowGroupMotion.Change rows, int rowCount, int childCount) { }
    private record Descendants(int count, int height) { }

    private final JTree tree;
    private final RowGroupMotion motion;

    TreeBranchMotion(JTree tree, Component owner) {
        this.tree = tree;
        motion = new RowGroupMotion(tree, owner);
    }

    Change beforeChange(TreePath path, boolean closing) {
        var branch = tree.getPathBounds(path);
        if (branch == null) {
            stop();
            return null;
        }
        var children = descendants(path, branch.y + branch.height);
        var rows = motion.beforeChange(path, branch, children.height(), closing);
        return rows == null ? null : new Change(path, rows, tree.getRowCount(), children.count());
    }

    void afterChange(Change change) {
        if (change == null) return;
        var branch = tree.getPathBounds(change.path());
        if (branch == null || branch.y + branch.height != change.rows().top()) return;
        var children = descendants(change.path(), change.rows().top());
        if (children.count() - change.childCount() == tree.getRowCount() - change.rowCount()) {
            motion.afterChange(change.rows(), children.height());
        }
    }

    void stop() { motion.stop(); }

    boolean paint(Graphics graphics, Consumer<Graphics> painter) { return motion.paint(graphics, painter); }

    MouseEvent mouseEvent(MouseEvent event) { return motion.mouseEvent(event); }

    private Descendants descendants(TreePath path, int top) {
        int row = tree.getRowForPath(path);
        int low = row + 1;
        int high = tree.getRowCount();
        // Visible descendants are the contiguous rows immediately after their parent.
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (path.isDescendant(tree.getPathForRow(middle))) low = middle + 1;
            else high = middle;
        }
        int count = low - row - 1;
        if (count == 0) return new Descendants(0, 0);
        var last = tree.getRowBounds(low - 1);
        return new Descendants(count, last.y + last.height - top);
    }
}
