package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Branch browser with the local-branch switch action formerly offered by the scratch buffer. */
final class GitBranchesPanel extends JPanel {
    private final DefaultListModel<String> model = new DefaultListModel<>();
    private final JList<String> branches = new JList<>(model);
    private final JLabel repository = new JLabel();
    private final JLabel status = new JLabel("Select a local branch to switch to it.");
    private final JButton switchBranch = FlatWorkbenchControls.button("Switch to branch");
    private final javax.swing.JTextField filter = FlatWorkbenchControls.search("Find a branch");
    private List<String> branchLines = List.of();
    private Function<String, String> switchAction;
    private Runnable refreshAction;

    static void showFor(Texteditor editor, String root, String listing,
                        Function<String, String> switchAction, Runnable refreshAction) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showFor(editor, root, listing, switchAction, refreshAction));
            return;
        }
        GitBranchesPanel dialog = new GitBranchesPanel(editor);
        dialog.load(root, listing, switchAction, refreshAction);
        SourceControlPanel.open(editor, SourceControlPanel.Section.BRANCHES, dialog);
    }

    private GitBranchesPanel(Texteditor editor) {
        super(new BorderLayout());
        JPanel header = new JPanel(new BorderLayout(0, 6));
        int inset = WorkbenchStyle.px(12);
        header.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        repository.putClientProperty("html.disable", true);
        header.add(repository, BorderLayout.NORTH);
        header.add(filter, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);
        branches.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        branches.setName("git.branches");
        WorkbenchStyle.emptyText(branches, "No branches match");
        var renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        branches.setCellRenderer(renderer);
        branches.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) updateSwitchAction();
        });
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterBranches(); }
            @Override public void removeUpdate(DocumentEvent event) { filterBranches(); }
            @Override public void changedUpdate(DocumentEvent event) { filterBranches(); }
        });
        filter.registerKeyboardAction(event -> {
            if (model.isEmpty()) return;
            if (branches.getSelectedIndex() < 0) branches.setSelectedIndex(0);
            branches.requestFocusInWindow();
        }, KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);
        branches.registerKeyboardAction(event -> switchSelection(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
        AccessibilitySupport.describe(branches, "Git branches", "Local and remote branches in the active repository.");
        JScrollPane scroll = new JScrollPane(branches);
        scroll.setBorder(BorderFactory.createEmptyBorder(0, inset, 0, inset));
        add(scroll, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
    }

    private JPanel actions() {
        JPanel footer = new JPanel(new BorderLayout(0, 8));
        footer.setBorder(BorderFactory.createEmptyBorder(12, 24, 18, 24));
        footer.add(status, BorderLayout.NORTH);
        status.putClientProperty("shed.muted", true);
        JPanel buttons = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 4, 2)));
        updateSwitchAction();
        switchBranch.addActionListener(event -> switchSelection());
        buttons.add(switchBranch);
        JButton refresh = FlatWorkbenchControls.button("Refresh");
        refresh.addActionListener(event -> refreshAction.run());
        buttons.add(refresh);
        footer.add(buttons, BorderLayout.CENTER);
        return footer;
    }

    private void load(String root, String listing, Function<String, String> switchAction, Runnable refreshAction) {
        this.switchAction = switchAction;
        this.refreshAction = refreshAction;
        if (!root.equals(repository.getText())) filter.setText("");
        repository.setText(root);
        repository.setToolTipText(root);
        branchLines = listing.lines().filter(line -> !line.isBlank() && !line.equals("(no branches)")).toList();
        filterBranches();
        status.setText("Select a local branch to switch to it.");
    }

    private void filterBranches() {
        String selected = branches.getSelectedValue();
        String query = filter.getText().strip().toLowerCase(Locale.ROOT);
        model.clear();
        branchLines.stream().filter(line -> line.toLowerCase(Locale.ROOT).contains(query)).forEach(model::addElement);
        if (selected != null) branches.setSelectedValue(selected, true);
        updateSwitchAction();
    }

    private String localSelection() {
        String row = branches.getSelectedValue();
        if (row == null || row.stripLeading().startsWith("* ") || row.stripLeading().startsWith("+ ")) return null;
        return TreeGitController.localBranchName(row);
    }

    private void updateSwitchAction() {
        boolean canSwitch = localSelection() != null;
        switchBranch.setVisible(canSwitch);
        switchBranch.setEnabled(canSwitch);
    }

    private void switchSelection() {
        String branch = localSelection();
        if (branch == null) return;
        String result = switchAction.apply(branch);
        status.setText(result);
        if ("Switch complete".equals(result)) refreshAction.run();
    }
}
