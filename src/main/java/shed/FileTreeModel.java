package shed;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Directory-backed model with stable nodes for surviving entries. */
final class FileTreeModel extends DefaultTreeModel {
    record Entry(File file, boolean directory) {
        Entry {
            file = file.getAbsoluteFile();
        }

        static Entry read(File file) {
            return new Entry(file, file.isDirectory());
        }
    }

    private final Function<File, File[]> children;

    FileTreeModel(File root) {
        super(new Node(Entry.read(root)), true);
        children = null;
    }

    FileTreeModel(File root, Function<File, File[]> children) {
        super(new Node(Entry.read(root)), true);
        this.children = children == null ? file -> new File[0] : children;
        loadChildren(rootNode());
    }

    Node rootNode() {
        return (Node) getRoot();
    }

    void loadChildren(Node node) {
        if (node == null || !node.directory() || node.childrenLoaded) return;
        install(node, entries(children.apply(node.file())));
    }

    static List<Entry> entries(File[] files) {
        if (files == null) return List.of();
        var entries = new ArrayList<Entry>(files.length);
        for (File file : files) if (file != null) entries.add(Entry.read(file));
        return entries;
    }

    List<File> loadedDirectories() {
        var result = new ArrayList<File>();
        var nodes = rootNode().breadthFirstEnumeration();
        while (nodes.hasMoreElements() && result.size() < 128) {
            var node = (Node) nodes.nextElement();
            if (node.childrenLoaded) result.add(node.file());
        }
        return List.copyOf(result);
    }

    void refreshListings(Map<File, File[]> listings) {
        var prepared = new LinkedHashMap<File, List<Entry>>();
        listings.forEach((file, children) -> prepared.put(file, entries(children)));
        installListings(prepared);
    }

    void installListings(Map<File, List<Entry>> listings) {
        var remaining = new java.util.HashMap<>(listings);
        installListings(rootNode(), remaining);
    }

    private void installListings(Node node, Map<File, List<Entry>> listings) {
        if (listings.isEmpty() || !node.directory()) return;
        var listed = listings.remove(node.file());
        if (listed != null) install(node, listed);
        for (int i = 0; i < node.getChildCount() && !listings.isEmpty(); i++) {
            installListings((Node) node.getChildAt(i), listings);
        }
    }

    private void install(Node node, List<Entry> entries) {
        node.childrenLoaded = true;
        if (matches(node, entries)) return;
        var previous = new LinkedHashMap<File, Node>();
        for (int i = 0; i < node.getChildCount(); i++) {
            var child = (Node) node.getChildAt(i);
            previous.put(child.file(), child);
        }
        node.removeAllChildren();
        for (Entry entry : entries) {
            Node old = previous.get(entry.file());
            node.add(old != null && old.directory() == entry.directory() ? old : new Node(entry));
        }
        nodeStructureChanged(node);
    }

    private static boolean matches(Node node, List<Entry> entries) {
        if (node.getChildCount() != entries.size()) return false;
        for (int i = 0; i < entries.size(); i++) {
            if (!entries.get(i).equals(((Node) node.getChildAt(i)).entry)) return false;
        }
        return true;
    }

    static final class Node extends DefaultMutableTreeNode {
        private final Entry entry;
        private boolean childrenLoaded;

        Node(Entry entry) {
            super(entry.file(), entry.directory());
            this.entry = entry;
        }

        File file() { return entry.file(); }
        boolean directory() { return entry.directory(); }
        boolean childrenLoaded() { return childrenLoaded; }

        @Override public String toString() {
            String name = file().getName();
            return name.isBlank() ? file().getAbsolutePath() : name;
        }
    }
}
