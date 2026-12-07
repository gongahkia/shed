package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

final class GitComparisonPanel extends JPanel {
    private static final int PAGE_SIZE = 300;
    private static final Revision WORKTREE = new Revision("Working tree", null, false);
    private static final Revision STAGED = new Revision("Staged changes", null, true);

    private record Revision(String label, String commit, boolean staged, String base) {
        Revision(String label, String commit, boolean staged) { this(label, commit, staged, null); }
        Revision(GitHistoryModel.Commit commit) { this(commit.display(), commit.hash(), false); }
        @Override public String toString() { return label; }
    }

    private record FileChoice(String path) {
        @Override public String toString() {
            return path == null ? "All changed files" : GitChangesWorkbenchModel.safePath(path);
        }
    }

    private final Texteditor editor;
    private final File root;
    private final ChangeDiffView diff = SourceControlPanel.diffView();
    private final JLabel state = new JLabel(" ");
    private final JLabel heading = new JLabel();
    private final javax.swing.JButton copy = FlatWorkbenchControls.button("Copy Diff");
    private final javax.swing.JButton older = FlatWorkbenchControls.button("Load Older Commits");
    private final javax.swing.JTextField search = FlatWorkbenchControls.search("Find a commit");
    private final DefaultListModel<Revision> rows = new DefaultListModel<>();
    private final JList<Revision> revisions = new JList<>(rows);
    private final JComboBox<FileChoice> files = new JComboBox<>();
    private final JPanel filePicker = new JPanel(new BorderLayout());
    private final ArrayList<Revision> history = new ArrayList<>();
    private int commitOffset;
    private int historyJob = -1;
    private int previewJob = -1;
    private long previewRequest;
    private boolean updating;
    private AsyncJobService.JobTask<String> standalonePatch;

    void reloadDiff() {
        if (standalonePatch != null) loadPatch(standalonePatch);
        else if (files.getSelectedIndex() >= 0) selectFile();
    }

    static void browse(Texteditor editor, File root, GitHistoryModel.Commit selected) {
        var dialog = new GitComparisonPanel(editor, "Git Diff", root, root.getAbsolutePath());
        dialog.addBrowser(selected);
        SourceControlPanel.open(editor, SourceControlPanel.Section.COMPARE, dialog);
        dialog.loadRevisions();
    }

    static void showText(Texteditor editor, String title, String context, String text) {
        var dialog = new GitComparisonPanel(editor, title, null, context);
        dialog.add(dialog.preview(false), BorderLayout.CENTER);
        dialog.render(text);
        SourceControlPanel.open(editor, SourceControlPanel.Section.COMPARE, dialog);
    }

    static void showPatch(Texteditor editor, String title, String context, AsyncJobService.JobTask<String> load) {
        showPatch(editor, SourceControlPanel.Section.COMPARE, title, context, load);
    }

    static void showPatch(Texteditor editor, SourceControlPanel.Section section, String title, String context,
            AsyncJobService.JobTask<String> load) {
        var panel = new GitComparisonPanel(editor, title, null, context);
        panel.add(panel.preview(false), BorderLayout.CENTER);
        SourceControlPanel.open(editor, section, panel);
        panel.standalonePatch = load;
        panel.loadPatch(load);
    }

    GitComparisonPanel(Texteditor editor, String title, File root, String context) {
        super(new BorderLayout());
        this.editor = editor;
        this.root = root;
        heading.putClientProperty("html.disable", true);
        copy.setText(title.equals("Git Reflog") ? "Copy Reflog" : "Copy Diff");
        heading.setText(context);
        heading.setToolTipText(context);
        diff.setName("git.diff.preview");
        AccessibilitySupport.describe(diff, title, "Read-only comparison for the selected revision and file.");
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        copy.setVisible(false);
        copy.setEnabled(false);
        copy.addActionListener(event -> {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(diff.getText()), null);
                state.setText("Copied to the clipboard.");
            } catch (IllegalStateException error) {
                state.setText("Clipboard unavailable. Try copying again.");
            }
        });
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, px(6), px(2)));
        actions.add(copy);
        var footer = new JPanel(new BorderLayout());
        footer.setBorder(BorderFactory.createEmptyBorder(px(6), px(12), px(6), px(12)));
        footer.add(state, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
    }

    File repository() { return root; }

    void inspect(GitGraphModel.Commit commit) {
        String refs = commit.decorations().isBlank() ? "" : " · " + commit.decorations();
        var revision = new Revision(commit.shortHash() + " · " + commit.subject() + refs, commit.hash(), false);
        if (revision.equals(revisions.getSelectedValue())) return;

        if (files.getParent() == null) add(preview(true), BorderLayout.CENTER);
        rows.clear();
        rows.addElement(revision);
        revisions.setSelectedIndex(0);
        selectRevision();
    }

    private JPanel preview(boolean showFiles) {
        var panel = new JPanel(new BorderLayout(0, px(8)));
        panel.setBorder(BorderFactory.createEmptyBorder(px(12), px(12), 0, px(12)));
        panel.setMinimumSize(new Dimension(0, 0));
        if (showFiles) {
            var header = new JPanel(new BorderLayout(0, px(8)));
            header.add(heading, BorderLayout.NORTH);
            files.setName("git.diff.files");
            files.setPrototypeDisplayValue(new FileChoice(null));
            var renderer = new DefaultListCellRenderer() {
                @Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value,
                        int index, boolean selected, boolean focused) {
                    super.getListCellRendererComponent(list, value, index, selected, focused);
                    if (index == -1 && value instanceof FileChoice choice && choice.path() != null) {
                        setText(GitChangesWorkbenchModel.safePath(choice.path().substring(choice.path().lastIndexOf('/') + 1)));
                    }
                    return this;
                }
            };
            renderer.putClientProperty("html.disable", true);
            files.setRenderer(renderer);
            files.addActionListener(event -> { if (!updating) selectFile(); });
            var label = new JLabel("Changed files");
            label.setLabelFor(files);
            filePicker.setLayout(new BorderLayout(px(8), 0));
            filePicker.add(label, BorderLayout.WEST);
            filePicker.add(files, BorderLayout.CENTER);
            filePicker.setVisible(false);
            header.add(filePicker);
            panel.add(header, BorderLayout.NORTH);
        } else panel.add(heading, BorderLayout.NORTH);
        panel.add(new JScrollPane(diff));
        return panel;
    }

    private void addBrowser(GitHistoryModel.Commit selected) {
        revisions.setName("git.diff.revisions");
        revisions.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        revisions.setCellRenderer(new DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value,
                    int index, boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                putClientProperty("html.disable", true);
                setToolTipText(getText());
                setBorder(BorderFactory.createEmptyBorder(px(6), px(8), px(6), px(8)));
                return this;
            }
        });
        revisions.setToolTipText("");
        AccessibilitySupport.describe(revisions, "Revisions", "Choose working changes, staged changes, or a commit.");
        revisions.addListSelectionListener(event -> {
            if (!updating && !event.getValueIsAdjusting()) selectRevision();
        });
        search.setName("git.diff.search");
        search.addActionListener(event -> {
            if (!rows.isEmpty()) {
                revisions.setSelectedIndex(0);
                revisions.requestFocusInWindow();
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterRevisions(); }
            @Override public void removeUpdate(DocumentEvent event) { filterRevisions(); }
            @Override public void changedUpdate(DocumentEvent event) { filterRevisions(); }
        });
        older.addActionListener(event -> loadRevisions());
        var sidebar = new JPanel(new BorderLayout(0, px(8)));
        sidebar.setBorder(BorderFactory.createEmptyBorder(px(12), px(12), 0, px(4)));
        sidebar.setPreferredSize(new Dimension(px(290), 0));
        sidebar.setMinimumSize(new Dimension(px(155), 0));
        sidebar.add(search, BorderLayout.NORTH);
        sidebar.add(new JScrollPane(revisions, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER));
        sidebar.add(older, BorderLayout.SOUTH);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, preview(true));
        split.setResizeWeight(0.25);
        add(split, BorderLayout.CENTER);
        var base = FlatWorkbenchControls.textField("Base ref");
        var target = FlatWorkbenchControls.textField("Target ref");
        var compare = FlatWorkbenchControls.button("Compare Refs");
        base.setName("git.compare.base");
        target.setName("git.compare.target");
        AccessibilitySupport.describe(base, "Base Git ref", "Enter a branch, tag, or commit.");
        AccessibilitySupport.describe(target, "Target Git ref", "Enter a branch, tag, or commit.");
        compare.addActionListener(event -> {
            String from = base.getText().strip();
            String to = target.getText().strip();
            if (from.isEmpty() || to.isEmpty()) { state.setText("Enter a base and target ref."); return; }
            var revision = new Revision(from + " → " + to, to, false, from);
            if (!history.contains(revision)) history.add(2, revision);
            search.setText("");
            filterRevisions();
            revisions.setSelectedValue(revision, true);
        });
        var refFields = new JPanel(new java.awt.GridLayout(1, 3, px(6), 0));
        refFields.setBorder(BorderFactory.createEmptyBorder(px(8), px(12), 0, px(12)));
        refFields.add(base); refFields.add(target); refFields.add(compare);
        refFields.setVisible(false);
        var showRefs = FlatWorkbenchControls.toggle("Compare Refs…");
        showRefs.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,
            com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        showRefs.addActionListener(event -> {
            refFields.setVisible(showRefs.isSelected());
            if (showRefs.isSelected()) base.requestFocusInWindow();
        });
        var compareHeader = new JPanel(new BorderLayout());
        var modes = new JPanel(new FlowLayout(FlowLayout.TRAILING, px(8), 0));
        modes.add(showRefs);
        compareHeader.add(modes, BorderLayout.NORTH);
        compareHeader.add(refFields, BorderLayout.SOUTH);
        add(compareHeader, BorderLayout.NORTH);
        target.addActionListener(event -> compare.doClick());
        history.add(WORKTREE);
        history.add(STAGED);
        if (selected != null) history.add(new Revision(selected));
        history.forEach(rows::addElement);
        // Select after the dialog is displayable so fast Git jobs can install their results.
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (isDisplayable()) revisions.setSelectedIndex(selected == null ? 0 : 2);
        });
    }

    private void loadRevisions() {
        older.setEnabled(false);
        int offset = commitOffset;
        historyJob = editor.asyncJobService.submit("Load Git revisions",
            token -> editor.treeGitController.gitDiffRevisions(root, offset, PAGE_SIZE, token), (job, commits, error) -> {
                if (!isDisplayable()) return;
                historyJob = -1;
                if (error != null) {
                    older.setEnabled(true);
                    state.setText(error.getMessage());
                    return;
                }
                commitOffset += commits.size();
                for (var commit : commits) {
                    var revision = new Revision(commit);
                    if (!history.contains(revision)) history.add(revision);
                }
                older.setVisible(commits.size() == PAGE_SIZE);
                older.setEnabled(older.isVisible());
                filterRevisions();
            });
    }

    private void filterRevisions() {
        var selected = revisions.getSelectedValue();
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        updating = true;
        try {
            rows.clear();
            for (var revision : history) {
                if (revision.label().toLowerCase(Locale.ROOT).contains(query)
                    || revision.commit() != null && revision.commit().startsWith(query)) rows.addElement(revision);
            }
            revisions.setSelectedValue(selected, true);
        } finally {
            updating = false;
        }
        if (!Objects.equals(selected, revisions.getSelectedValue())) selectRevision();
    }

    private void selectRevision() {
        long request = beginPreview();
        updating = true;
        files.removeAllItems();
        files.setEnabled(false);
        filePicker.setVisible(false);
        updating = false;
        var revision = revisions.getSelectedValue();
        if (revision == null) {
            heading.setText(root.getAbsolutePath());
            heading.setToolTipText(heading.getText());
            state.setText("Choose a revision to compare.");
            return;
        }
        heading.setText(revision.label());
        heading.setToolTipText(revision.label());
        state.setText("Loading changed files…");
        previewJob = editor.asyncJobService.submit("Load changed files",
            token -> editor.treeGitController.gitDiffFiles(root, revision.base(), revision.commit(), revision.staged(), token), (job, paths, error) -> {
                if (!finishPreview(request, error)) return;
                updating = true;
                try {
                    files.addItem(new FileChoice(null));
                    for (String path : paths) files.addItem(new FileChoice(path));
                    files.setEnabled(!paths.isEmpty());
                    filePicker.setVisible(paths.size() > 1);
                } finally {
                    updating = false;
                }
                selectFile();
            });
    }

    private void selectFile() {
        var revision = revisions.getSelectedValue();
        if (revision == null || !(files.getSelectedItem() instanceof FileChoice choice)) return;
        String path = choice.path();
        files.setToolTipText(path == null ? null : choice.toString());
        loadPatch(token -> editor.treeGitController.gitDiffPatch(root, revision.base(), revision.commit(), revision.staged(), path, token));
    }

    private long beginPreview() {
        long request = ++previewRequest;
        if (previewJob >= 0) editor.asyncJobService.cancel(previewJob);
        previewJob = -1;
        diff.setText("");
        copy.setVisible(false);
        copy.setEnabled(false);
        return request;
    }

    private boolean finishPreview(long request, Exception error) {
        if (!isDisplayable() || request != previewRequest) return false;
        previewJob = -1;
        if (error == null) return true;
        state.setText(error.getMessage());
        return false;
    }

    private void loadPatch(AsyncJobService.JobTask<String> load) {
        long request = beginPreview();
        state.setText("Loading diff…");
        previewJob = editor.asyncJobService.submit("Load Git diff", load, (job, text, error) -> {
            if (finishPreview(request, error) && text != null) render(text);
        });
    }

    private void render(String text) {
        diff.showPatch(text.isBlank() ? "No changes to display." : text, editor.editorUiController.resolveGitDiffFont());
        state.setText(" ");
        copy.setVisible(!text.isBlank());
        copy.setEnabled(!text.isBlank());
    }

    private int px(int pixels) { return UiZoom.scale(pixels, editor.configManager.getUiZoom()); }

    @Override public void removeNotify() {
        previewRequest++;
        if (historyJob >= 0) editor.asyncJobService.cancel(historyJob);
        if (previewJob >= 0) editor.asyncJobService.cancel(previewJob);
        super.removeNotify();
    }
}
