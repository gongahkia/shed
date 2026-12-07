package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

final class LspHierarchyDialog extends JDialog {
    interface ChildrenLoader { List<LspClient.HierarchyItem> load(LspClient.HierarchyItem item) throws Exception; }
    private static final class Node extends DefaultMutableTreeNode {
        private boolean loaded;
        Node(LspClient.HierarchyItem item) { super(item); add(new DefaultMutableTreeNode("Loading…")); }
        LspClient.HierarchyItem item() { return getUserObject() instanceof LspClient.HierarchyItem item ? item : null; }
        @Override public String toString() { return String.valueOf(getUserObject()); }
    }

    private final Texteditor editor;
    private final List<LspClient.HierarchyItem> roots;
    private final ChildrenLoader childrenLoader;
    private final JTree tree;
    private final TreeBranchMotion branchMotion;
    private TreeBranchMotion.Change pendingBranchChange;
    private boolean replacingChildren;
    private final JTextArea details = new JTextArea();
    private final JTextField filter = FlatWorkbenchControls.search("Filter root symbols");
    private final JLabel status = new JLabel();
    private final JButton open = FlatWorkbenchControls.button("Open Source");

    static void show(Texteditor editor, String title, List<LspClient.HierarchyItem> roots, ChildrenLoader loader) {
        if (editor == null) return;
        new LspHierarchyDialog(editor, title, roots, loader).setVisible(true);
    }

    private LspHierarchyDialog(Texteditor editor, String title, List<LspClient.HierarchyItem> roots, ChildrenLoader loader) {
        super(editor, title, false);
        this.editor = editor;
        this.roots = roots == null ? List.of() : List.copyOf(roots);
        this.childrenLoader = loader;
        tree = new JTree() {
            @Override protected void paintComponent(Graphics graphics) {
                if (!branchMotion.paint(graphics, super::paintComponent)) super.paintComponent(graphics);
            }

            @Override protected void processMouseEvent(MouseEvent event) {
                MouseEvent adjusted = branchMotion.mouseEvent(event);
                if (adjusted != null) super.processMouseEvent(adjusted);
                if (adjusted == null || adjusted.isConsumed()) event.consume();
            }

            @Override public void fireTreeExpanded(TreePath path) {
                super.fireTreeExpanded(path);
                finishBranchChange(path);
            }

            @Override public void fireTreeCollapsed(TreePath path) {
                super.fireTreeCollapsed(path);
                finishBranchChange(path);
            }
        };
        branchMotion = new TreeBranchMotion(tree, editor.getRootPane());
        int inset = WorkbenchStyle.px(12);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, inset));
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(surface);
        add(filter, BorderLayout.NORTH);
        AccessibilitySupport.describe(filter, "Filter root symbols", "Filter the starting symbols by name or detail.");
        AccessibilitySupport.describe(tree, "Symbol hierarchy", "Expand symbols to load their related symbols.");
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        var renderer = new javax.swing.tree.DefaultTreeCellRenderer() {
            @Override public java.awt.Component getTreeCellRendererComponent(JTree source, Object value, boolean selected,
                    boolean expanded, boolean leaf, int row, boolean focused) {
                super.getTreeCellRendererComponent(source, value, selected, expanded, leaf, row, focused);
                setIcon(value instanceof Node ? WorkbenchIcons.CODE : null);
                return this;
            }
        };
        renderer.putClientProperty("html.disable", true);
        tree.setCellRenderer(renderer);
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override public void treeWillExpand(TreeExpansionEvent event) {
                TreePath path = event.getPath();
                if (!replacingChildren) pendingBranchChange = branchMotion.beforeChange(path, false);
                loadChildren(path);
            }

            @Override public void treeWillCollapse(TreeExpansionEvent event) {
                if (!replacingChildren) pendingBranchChange = branchMotion.beforeChange(event.getPath(), true);
            }
        });
        tree.addTreeSelectionListener(event -> showDetails());
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && tree.getPathForLocation(event.getX(), event.getY()) != null) openSelected();
            }
        });
        tree.addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent event) { if (event.getKeyCode() == KeyEvent.VK_ENTER) openSelected(); } });
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { rebuild(); }
            @Override public void removeUpdate(DocumentEvent event) { rebuild(); }
            @Override public void changedUpdate(DocumentEvent event) { rebuild(); }
        });
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree), new JScrollPane(details));
        split.setResizeWeight(0.55);
        add(split, BorderLayout.CENTER);
        var footer = new JPanel(new BorderLayout(inset, 0));
        status.putClientProperty("shed.muted", true);
        footer.add(status, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(6), 0));
        open.addActionListener(event -> openSelected());
        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        actions.add(open);
        actions.add(close);
        footer.add(actions, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        filter.addActionListener(event -> openSelected());
        editor.editorUiController.prepareDialog(this, 820, 520);
        pack();
        split.setDividerLocation(0.55);
        setLocationRelativeTo(editor);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        rebuild();
        SwingUtilities.invokeLater(() -> filter.requestFocusInWindow());
    }

    private void rebuild() {
        branchMotion.stop();
        pendingBranchChange = null;
        String query = filter.getText() == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Hierarchy");
        for (LspClient.HierarchyItem item : roots) {
            if (query.isBlank() || (item.getName() + " " + item.getDetail()).toLowerCase(Locale.ROOT).contains(query)) root.add(new Node(item));
        }
        tree.setModel(new DefaultTreeModel(root));
        tree.expandPath(new TreePath(root));
        if (tree.getRowCount() > 0) tree.setSelectionRow(0);
        else showDetails();
        int matches = root.getChildCount();
        status.setText(matches == 0 ? "No matching root symbols" : matches + (matches == 1 ? " root symbol" : " root symbols"));
    }

    private void finishBranchChange(TreePath path) {
        if (pendingBranchChange == null || !pendingBranchChange.path().equals(path)) return;
        var change = pendingBranchChange;
        pendingBranchChange = null;
        branchMotion.afterChange(change);
    }

    private void loadChildren(TreePath path) {
        if (!(path.getLastPathComponent() instanceof Node node) || node.loaded || childrenLoader == null) return;
        node.loaded = true;
        LspClient.HierarchyItem item = node.item();
        if (item == null) return;
        var model = (DefaultTreeModel) tree.getModel();
        editor.asyncJobService.submit("LSP hierarchy children", token -> childrenLoader.load(item), (job, children, error) -> {
            if (!isDisplayable() || tree.getModel() != model) return;
            boolean expanded = tree.isExpanded(path);
            var change = expanded ? branchMotion.beforeChange(path, false) : null;
            node.removeAllChildren();
            if (error != null) node.add(new DefaultMutableTreeNode("Unavailable: " + error.getMessage()));
            else if (children == null || children.isEmpty()) node.add(new DefaultMutableTreeNode("No children"));
            else for (LspClient.HierarchyItem child : children) node.add(new Node(child));
            replacingChildren = true;
            try {
                model.reload(node);
                if (expanded) tree.expandPath(path);
            } finally {
                replacingChildren = false;
            }
            branchMotion.afterChange(change);
        });
    }

    @Override public void dispose() {
        branchMotion.stop();
        super.dispose();
    }

    private void showDetails() {
        Object selected = tree.getLastSelectedPathComponent();
        open.setEnabled(selected instanceof Node);
        if (!(selected instanceof Node node)) {
            details.setText("");
            return;
        }
        LspClient.HierarchyItem item = node.item();
        details.setText(item.getName() + (item.getDetail().isBlank() ? "" : "\n" + item.getDetail()) + "\n\n" + item.getUri()
            + ":" + (item.getLine() + 1) + ":" + (item.getCharacter() + 1));
        details.setCaretPosition(0);
    }

    private void openSelected() {
        Object selected = tree.getLastSelectedPathComponent();
        if (!(selected instanceof Node node) || node.item() == null) return;
        LspClient.HierarchyItem item = node.item();
        String result = editor.lspController.openLspLocation(new LspClient.Location(item.getUri(), item.getLine(), item.getCharacter()), "hierarchy");
        editor.showMessage(result);
        if (result.startsWith("Opened")) dispose();
    }
}
