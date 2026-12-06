package shed;

import static shed.FlatWorkbenchControls.menuItem;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

final class TestsToolPanel implements ToolWindowHost.ToolSurface {
    private record Node(String label, TestService.TestCase test) { @Override public String toString() { return label; } }
    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final JComboBox<String> roots = new JComboBox<>() {
        @Override public java.awt.Dimension getPreferredSize() {
            java.awt.Dimension size = super.getPreferredSize();
            size.width = Math.min(size.width, WorkbenchStyle.px(240));
            return size;
        }
    };
    private final JComboBox<String> status = new JComboBox<>(new String[] {"All", "Unknown", "Passed", "Failed", "Skipped", "Errored"});
    private final JTextField filter = FlatWorkbenchControls.search("Filter tests");
    private final JLabel rootLabel = new JLabel("Root");
    private JButton runSelection, rerunFailed, cancel;
    private final JLabel state = new JLabel();
    private final JTree tree = new JTree(new DefaultMutableTreeNode("Tests"));
    private final JTextArea output = new JTextArea();
    private boolean refreshing, renderingTree;
    private java.util.List<TestService.TestCase> displayedTests;
    private String displayedFilter = "", displayedTest;
    private Path displayedRoot;
    private String summaryOutput = "";

    TestsToolPanel(Texteditor editor, ToolWindowHost host) {
        this.editor = editor;
        filter.setColumns(16);
        panel.setBorder(BorderFactory.createEmptyBorder(5, 7, 7, 7));
        panel.add(toolbar(), BorderLayout.NORTH);
        output.setEditable(false);
        output.setLineWrap(false);
        tree.addTreeSelectionListener(this::selected);
        tree.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent event) { if (event.getClickCount() == 2) message(editor.testController.open(selectedTest())); } });
        filter.getDocument().addDocumentListener(new DocumentListener() { @Override public void insertUpdate(DocumentEvent event) { refreshTree(); } @Override public void removeUpdate(DocumentEvent event) { refreshTree(); } @Override public void changedUpdate(DocumentEvent event) { refreshTree(); } });
        status.addActionListener(event -> { if (!refreshing) refreshTree(); });
        roots.addActionListener(event -> { if (!refreshing && roots.getSelectedItem() != null) { editor.testController.selectRoot(Path.of(String.valueOf(roots.getSelectedItem()))); refresh(); } });
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree), new JScrollPane(output));
        split.setResizeWeight(0.47);
        panel.add(split, BorderLayout.CENTER);
        AccessibilitySupport.describe(tree, "Tests", "Discovered tests grouped by adapter and suite. Enter or double-click opens source; running tests is a separate explicit action.");
        AccessibilitySupport.describe(filter, "Filter tests", "Filter discovered tests by name or adapter.");
        tree.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "openTest");
        tree.getActionMap().put("openTest", new javax.swing.AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent event) { message(editor.testController.open(selectedTest())); }
        });
        AccessibilitySupport.describe(roots, "Test workspace folder", "Select the workspace folder whose tests to discover or run. The full path is available in the tooltip.");
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { filter.requestFocusInWindow(); }

    private JPanel toolbar() {
        JPanel panel = new JPanel(new BorderLayout(6, 4));
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        rootLabel.setLabelFor(roots);
        filters.add(rootLabel);
        filters.add(roots);
        JLabel statusLabel = new JLabel("Show");
        statusLabel.setLabelFor(status);
        filters.add(statusLabel);
        filters.add(status);
        filters.add(filter);
        panel.add(filters, BorderLayout.NORTH);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 3));
        var discover = button("Discover Tests", () -> message(editor.testController.refresh(editor.testController.selectedRoot()).message()));
        discover.setToolTipText("Discover tests with the workspace’s test runner.");
        controls.add(discover);
        controls.add(button("Run All", () -> message(editor.testController.runAll(editor.testController.selectedRoot()))));
        controls.add(runSelection = button("Run Selection", () -> message(editor.testController.runSelection(editor.testController.selectedRoot(), selectedTest()))));
        controls.add(rerunFailed = button("Rerun Failed", () -> message(editor.testController.rerunFailed(editor.testController.selectedRoot()))));
        controls.add(cancel = button("Cancel", () -> message(editor.testController.cancel(editor.testController.selectedRoot()))));
        controls.add(FlatWorkbenchControls.more(
            menuItem("Debug Selection", () -> message(editor.testController.debugSelection(editor.testController.selectedRoot(), selectedTest()))),
            menuItem("Watch", () -> message(editor.testController.handle("watch"))),
            menuItem("Stop Watch", () -> message(editor.testController.handle("unwatch"))),
            menuItem("List CTest Presets", () -> message(editor.testController.handle("ctest list"))),
            menuItem("CTest Preset…", this::selectCtestPreset),
            menuItem("Import Coverage…", this::importCoverage),
            menuItem("Clear Coverage", () -> message(editor.testController.clearCoverage(editor.testController.selectedRoot())))));
        panel.add(controls, BorderLayout.CENTER);
        panel.add(state, BorderLayout.SOUTH);
        return panel;
    }

    @Override public void refresh() {
        if (refreshing) return;
        refreshing = true;
        try {
            Path selected = editor.testController.selectedRoot();
            String previous = roots.getSelectedItem() == null ? "" : String.valueOf(roots.getSelectedItem());
            roots.removeAllItems();
            for (Path root : editor.testController.rootsForPanel()) roots.addItem(root.toString());
            roots.setSelectedItem(selected.toString());
            if (roots.getSelectedIndex() < 0 && !previous.isBlank()) roots.setSelectedItem(previous);
            roots.setVisible(roots.getItemCount() > 1);
            rootLabel.setVisible(roots.isVisible());
            roots.setToolTipText(String.valueOf(roots.getSelectedItem()));
            TestController.Snapshot snapshot = editor.testController.snapshot(selected);
            boolean failed = snapshot.tests().stream().anyMatch(test -> test.status().failed());
            rerunFailed.setVisible(failed);
            cancel.setVisible(snapshot.runningJobs() > 0);
            WorkbenchStyle.message(state, (snapshot.runningJobs() > 0 ? "running " + snapshot.runningJobs() + " — " : "")
                + (snapshot.diagnostics().isEmpty() ? summary(snapshot) : snapshot.diagnostics().getFirst()),
                !snapshot.diagnostics().isEmpty() || failed ? "error" : null);
            refreshTree(snapshot);
        } finally { refreshing = false; }
    }

    private void refreshTree() { refreshTree(editor.testController.snapshot(editor.testController.selectedRoot())); }
    private void refreshTree(TestController.Snapshot snapshot) {
        summaryOutput = snapshot.output();
        String filterKey = filter.getText() + "\u0000" + status.getSelectedItem();
        Path rootPath = editor.testController.selectedRoot();
        if (!java.util.Objects.equals(displayedTests, snapshot.tests()) || !displayedFilter.equals(filterKey) || !rootPath.equals(displayedRoot)) {
            TestService.TestCase prior = selectedTest();
            boolean first = displayedTests == null || !rootPath.equals(displayedRoot);
            String selectedKey = first || prior == null ? null : testKey(prior);
            java.util.Set<String> expanded = new java.util.HashSet<>();
            var oldRoot = (DefaultMutableTreeNode) tree.getModel().getRoot();
            var oldNodes = oldRoot.preorderEnumeration();
            while (oldNodes.hasMoreElements()) {
                var node = (DefaultMutableTreeNode) oldNodes.nextElement();
                TreePath path = new TreePath(node.getPath());
                if (!node.isLeaf() && tree.isExpanded(path)) expanded.add(groupKey(path));
            }
            DefaultMutableTreeNode root = new DefaultMutableTreeNode(snapshot.tests().isEmpty()
                ? "No tests discovered yet" : "Tests — " + snapshot.tests().size());
            Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
            for (TestService.TestCase test : snapshot.tests()) {
                if (!matches(test)) continue;
                String adapter = test.adapterId().isBlank() ? "unknown" : test.adapterId();
                DefaultMutableTreeNode adapterNode = groups.computeIfAbsent(adapter, key -> { var node = new DefaultMutableTreeNode(key); root.add(node); return node; });
                String suite = test.suite().isBlank() ? "tests" : test.suite();
                DefaultMutableTreeNode suiteNode = groups.computeIfAbsent(adapter + "\u0000" + suite, ignored -> { var node = new DefaultMutableTreeNode(suite); adapterNode.add(node); return node; });
                suiteNode.add(new DefaultMutableTreeNode(new Node(marker(test.status()) + " " + test.name(), test)));
            }
            if (root.getChildCount() == 0 && !snapshot.tests().isEmpty()) root.setUserObject("No tests match the current filters");
            renderingTree = true;
            try {
                tree.setModel(new DefaultTreeModel(root));
                var nodes = root.preorderEnumeration();
                while (nodes.hasMoreElements()) {
                    var node = (DefaultMutableTreeNode) nodes.nextElement(); TreePath path = new TreePath(node.getPath());
                    if (!node.isLeaf() && (first || expanded.contains(groupKey(path)))) tree.expandPath(path);
                    if (node.getUserObject() instanceof Node item && testKey(item.test()).equals(selectedKey)) tree.setSelectionPath(path);
                }
            } finally { renderingTree = false; }
            displayedTests = snapshot.tests(); displayedFilter = filterKey; displayedRoot = rootPath;
        }
        selected(null);
    }

    private static String groupKey(TreePath path) {
        Object[] elements = path.getPath(); StringBuilder key = new StringBuilder();
        for (int i = 1; i < elements.length; i++) key.append('\u0000').append(elements[i]);
        return key.toString();
    }

    private static String testKey(TestService.TestCase test) { return test.adapterId() + "\u0000" + test.id() + "\u0000" + test.file(); }

    private boolean matches(TestService.TestCase test) {
        String required = String.valueOf(status.getSelectedItem()).toLowerCase(Locale.ROOT);
        if (!"all".equals(required) && !test.status().name().toLowerCase(Locale.ROOT).equals(required)) return false;
        String query = filter.getText() == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
        return query.isBlank() || (test.adapterId() + " " + test.label() + " " + test.id()).toLowerCase(Locale.ROOT).contains(query);
    }

    private TestService.TestCase selectedTest() {
        TreePath path = tree.getSelectionPath();
        if (path == null) return null;
        Object value = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        return value instanceof Node node ? node.test() : null;
    }

    private void selected(TreeSelectionEvent event) {
        if (renderingTree) return;
        TestService.TestCase test = selectedTest();
        runSelection.setVisible(test != null);
        if (test == null) { ToolOutput.update(output, summaryOutput, displayedTest != null); displayedTest = null; return; }
        String details = test.label() + "\nstatus: " + test.status().name().toLowerCase(Locale.ROOT) + "\nduration: " + test.durationMillis() + "ms\n";
        String key = testKey(test);
        ToolOutput.update(output, details + (test.output().isBlank() ? "" : "\n" + test.output()), !key.equals(displayedTest));
        displayedTest = key;
    }

    private void message(String value) { editor.showMessage(value); refresh(); }
    private void importCoverage() {
        JFileChooser chooser = new JFileChooser(editor.testController.selectedRoot().toFile());
        chooser.setDialogTitle("Import coverage report");
        editor.editorUiController.applyUiTheme(chooser);
        if (chooser.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
            message(editor.testController.importCoverage(editor.testController.selectedRoot(), chooser.getSelectedFile().toPath()));
        }
    }
    private static JButton button(String label, Runnable action) { JButton button = FlatWorkbenchControls.button(label); button.addActionListener(event -> action.run()); return button; }
    private static String marker(TestService.Status value) { return switch (value) { case PASSED -> "✓"; case FAILED -> "✗"; case ERRORED -> "!"; case SKIPPED -> "–"; case UNKNOWN -> "·"; }; }
    private static String summary(TestController.Snapshot value) {
        long failed = value.tests().stream().filter(test -> test.status().failed()).count();
        String coverage = value.coverage().lines() == 0 ? "" : " — coverage " + value.coverage().display();
        String preset = value.ctestPreset().isBlank() ? "" : " — CTest preset " + value.ctestPreset();
        String watch = value.continuous() ? " — continuous" : "";
        return (value.tests().isEmpty() ? "Discover tests in the selected workspace." : value.tests().size() + " tests" + (failed == 0 ? "" : ", " + failed + " failing")) + coverage + preset + watch;
    }

    private void selectCtestPreset() {
        String preset = JOptionPane.showInputDialog(panel, "CTest test preset name:", "Use CTest Preset", JOptionPane.PLAIN_MESSAGE);
        if (preset == null) return;
        message(editor.testController.handle("ctest use " + preset));
    }
}
