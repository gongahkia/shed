package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

final class GitChangesToolPanel implements ToolWindowHost.ToolSurface {
    private final Texteditor editor;
    private final ToolWindowHost host;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final JLabel repository = new JLabel("Loading repository…");
    private final JLabel state = new JLabel(" ");
    private final DefaultTableModel changes = new DefaultTableModel(new Object[] {"Area", "Status", "File"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable changeTable = new JTable(changes);
    private final ChangeDiffView diff = SourceControlPanel.diffView();
    private final ChangePulse pulse=new ChangePulse(changeTable);
    private boolean observedDiffDirty;
    private final JPanel commitActions = new JPanel(new BorderLayout(6, 0));
    private final JPanel hunkActions = new JPanel(new BorderLayout(6, 0));
    private final JLabel selectedFile = new JLabel(" ");
    private final javax.swing.JToggleButton showHunks = FlatWorkbenchControls.toggle("Hunks");
    private File draftRoot;
    private final JTextField commit = FlatWorkbenchControls.textField("Commit message");
    private final JButton openFile = button("Open", this::open);
    private final javax.swing.JComboBox<Object> hunks = new javax.swing.JComboBox<>();
    private final JButton stageHunk = button("Stage Hunk", this::stageHunk);
    private boolean hunkUpdating;
    private boolean hunkWorking;
    private final JButton stageChange = button("Stage", this::toggleStage);
    private final JButton commitButton = button("Commit", this::commit);
    private final JMenuItem revertChange = FlatWorkbenchControls.menuItem("Revert Changes…", this::revert);
    private final List<GitChangesWorkbenchModel.Change> visibleChanges = new ArrayList<>();
    private final JPanel pages=new JPanel(new java.awt.CardLayout());
    private final GitGraphCanvas historyGraph;
    private final JScrollPane historyScroll;
    private GitHistoryPaging historyPaging=new GitHistoryPaging(100);
    private final JPanel historyInspector = new JPanel(new BorderLayout());
    private GitComparisonPanel commitInspector;
    private final JButton olderCommits = button("Load older commits", () -> {
        historyPaging.retry();
        loadOlderHistory();
    });
    private GitGraphModel.Snapshot historySnapshot;
    private boolean historyVisible;
    private int historyLimit=100;
    private long historyGeneration;
    private int historyJob=-1;
    private long snapshotWorkspace=-1,historyWorkspace=-1;
    private GitChangesWorkbenchModel.Snapshot snapshot;
    private GitChangesWorkbenchModel.Diff selectedDiff;
    private long statusGeneration;
    private long diffGeneration;
    private final javax.swing.Timer autoRefreshTimer;
    private boolean statusLoading;
    private boolean refreshQueued;
    private boolean closed;

    GitChangesToolPanel(Texteditor editor, ToolWindowHost host) {
        this.editor = editor;
        WorkbenchStyle.emptyText(changeTable, "No changes to display");
        this.host = host;
        historyGraph = new GitGraphCanvas(editor.configManager, editor::resolveUiFont,
            selected -> inspectCommit());
        historyGraph.setName("git.history");
        historyScroll = new JScrollPane(historyGraph);
        panel.setName("git.changes");
        repository.setName("git.repository");
        repository.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        panel.add(header(), BorderLayout.NORTH);
        var changePage=new JPanel(new BorderLayout(6,6));changePage.add(content());changePage.add(actions(),BorderLayout.SOUTH);pages.add(changePage,"changes");
        pages.add(historyPage(), "history");
        panel.add(pages, BorderLayout.CENTER);
        panel.add(state, BorderLayout.SOUTH);
        changeTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        changeTable.getTableHeader().setReorderingAllowed(false);
        changeTable.setShowGrid(false);
        sizeColumns();
        changeTable.getColumnModel().getColumn(2).setPreferredWidth(220);
        changeTable.getSelectionModel().addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) loadDiff(); });
        diff.setName("git.changeDiff");changeTable.setName("git.changeFiles");
        changeTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean selected,boolean focused,int row,int column) {
                putClientProperty("html.disable", true);
                super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                var change = visibleChanges.get(row);
                String status = String.valueOf(table.getValueAt(row, 1));
                var accent = ChangePulse.color(switch (status) {
                    case "Deleted" -> "D";
                    case "Added", "Untracked" -> "A";
                    default -> "M";
                });
                var background = selected ? table.getSelectionBackground() : table.getBackground();
                var foreground = selected ? table.getSelectionForeground()
                    : column == 1 && accent != null ? accent : table.getForeground();
                setBackground(ChangePulse.tint(background, accent, pulse.strength(change.path())));
                setForeground(AccessibilitySupport.readableText(foreground, getBackground()));
                if (column == 2) {
                    String path = change.displayPath();
                    setText(path.substring(path.lastIndexOf('/') + 1));
                }
                setBorder(BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(8), 0, WorkbenchStyle.px(8)));
                setToolTipText(change.displayPath());
                return this;
            }
        });
        installActivation(changeTable, "openGitChange", this::openSelectedChange);
        AccessibilitySupport.describe(changeTable, "Git changes",
            "Select a file to preview its diff. Enter or double-click opens the source file.");
        updateSelectionActions();
        autoRefreshTimer = new javax.swing.Timer(editor.configManager.getGitAutoRefreshIntervalMs(), event -> refreshIfChanged());
        autoRefreshTimer.start();
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { (historyVisible ? historyGraph : changeTable).requestFocusInWindow(); }

    @Override public void close() {
        closed = true; pulse.close();autoRefreshTimer.stop(); statusGeneration++; diffGeneration++;historyGeneration++;if(historyJob>=0)editor.asyncJobService.cancel(historyJob);
    }

    private JPanel header() {
        var header = new JPanel(new BorderLayout(0, 6));
        header.add(repository, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        var refresh = FlatWorkbenchControls.button(null, WorkbenchIcons.REFRESH);
        refresh.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,
            com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        refresh.setToolTipText("Refresh");
        AccessibilitySupport.describe(refresh, "Refresh", "Reload repository status.");
        refresh.addActionListener(event -> refresh());
        actions.add(refresh);
        var more = FlatWorkbenchControls.more(revertChange);
        more.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,
            com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        actions.add(more);
        header.add(actions, BorderLayout.EAST);
        return header;
    }

    private java.awt.Component content() {
        JScrollPane files = new JScrollPane(changeTable);
        files.setBorder(BorderFactory.createEmptyBorder());
        files.setViewportBorder(null);
        var patch = new JPanel(new BorderLayout(4, 4));
        selectedFile.putClientProperty("html.disable", true);
        selectedFile.setMinimumSize(new java.awt.Dimension(0, 0));
        showHunks.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,
            com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        showHunks.addActionListener(event -> {
            if (!showHunks.isSelected() && hunks.getItemCount() > 0) hunks.setSelectedIndex(0);
            updateSelectionActions();
        });
        var patchHeading = new JPanel(new BorderLayout(6, 0));
        patchHeading.add(selectedFile, BorderLayout.CENTER);
        patchHeading.add(showHunks, BorderLayout.EAST);
        hunkActions.add(hunks, BorderLayout.CENTER);
        hunkActions.add(stageHunk, BorderLayout.EAST);
        var patchHeader = new JPanel(new BorderLayout(0, 4));
        patchHeader.add(patchHeading, BorderLayout.NORTH);
        patchHeader.add(hunkActions, BorderLayout.SOUTH);
        patch.add(patchHeader, BorderLayout.NORTH);
        patch.add(new JScrollPane(diff), BorderLayout.CENTER);
        hunks.setName("git.workingCopy.hunks");
        hunks.addActionListener(event -> {
            if (hunkUpdating || selectedDiff == null) return;
            int index = hunks.getSelectedIndex() - 1;
            String part = GitHunkNavigation.patchAt(selectedDiff.content(), index);
            showFilePatch(part == null ? selectedDiff.content() : part);
            updateSelectionActions();
        });
        AccessibilitySupport.describe(hunks, "Diff hunk", "Inspect a hunk or the entire file diff.");
        files.setMinimumSize(new java.awt.Dimension(0, 0));
        patch.setMinimumSize(new java.awt.Dimension(0, 0));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, files, patch);
        split.setResizeWeight(0.33);
        split.addHierarchyListener(new java.awt.event.HierarchyListener() {
            @Override public void hierarchyChanged(java.awt.event.HierarchyEvent event) {
                if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0 || !split.isShowing()) return;
                split.removeHierarchyListener(this);
                javax.swing.SwingUtilities.invokeLater(() -> split.setDividerLocation(0.33));
            }
        });
        return split;
    }

    private JPanel actions() {
        JPanel panel = new JPanel(new BorderLayout(6, 0));
        JPanel fileActions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEFT, 4, 2)));
        fileActions.add(openFile);
        fileActions.add(stageChange);
        panel.add(fileActions, BorderLayout.NORTH);
        commit.setName("git.commit.message");
        commitActions.add(commit, BorderLayout.CENTER);
        AccessibilitySupport.describe(commit, "Commit message", "Write a message, then choose Commit explicitly. Opening Git does not commit changes.");
        commitActions.add(commitButton, BorderLayout.EAST);
        commit.addActionListener(event -> { if (commitButton.isEnabled()) commit(); });
        commit.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent event) { updateCommitAction(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent event) { updateCommitAction(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent event) { updateCommitAction(); }
        });
        panel.add(commitActions, BorderLayout.CENTER);
        return panel;
    }

    void reloadDiff() {
        if (!historyVisible) loadDiff();
        else if (commitInspector != null) commitInspector.reloadDiff();
    }

    @Override public void refresh() {
        if(historyVisible){loadHistory();return;}
        requestRefresh(false);
    }

    void observeExternalChanges(java.nio.file.Path root,java.util.Set<String> recent){
        if(closed||snapshot==null||snapshot.root().isBlank()||recent.isEmpty())return;
        var repository=java.nio.file.Path.of(snapshot.root()).toAbsolutePath().normalize();var paths=new java.util.HashSet<String>();
        for(String name:recent){var path=root.resolve(name).normalize();if(path.startsWith(repository))paths.add(repository.relativize(path).toString());}
        pulse.flash(paths);var selected=selected();observedDiffDirty|=selected!=null&&paths.contains(selected.path());
        if(panel.isShowing()&&host.isSelected(ToolWindowHost.Tab.GIT))requestRefresh(true);
    }
    @Override public void refreshAppearance() {
        int inset = WorkbenchStyle.px(8);
        panel.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        diff.refreshAppearance(editor.editorUiController.resolveGitDiffFont());
        changeTable.setFont(editor.resolveUiFont());
        changeTable.setRowHeight(Math.max(WorkbenchStyle.px(26), changeTable.getFontMetrics(changeTable.getFont()).getHeight() + WorkbenchStyle.px(6)));
        historyGraph.revalidate();
        historyGraph.repaint();
        sizeColumns();
    }

    private void sizeColumns() {
        var metrics = changeTable.getFontMetrics(changeTable.getFont());
        setColumnWidth(0, metrics.stringWidth("Unstaged") + WorkbenchStyle.px(28));
        setColumnWidth(1, metrics.stringWidth("Untracked") + WorkbenchStyle.px(28));
    }

    private void setColumnWidth(int column, int width) {
        var tableColumn = changeTable.getColumnModel().getColumn(column);
        tableColumn.setMinWidth(width);
        tableColumn.setMaxWidth(width);
        tableColumn.setPreferredWidth(width);
    }

    private static void installActivation(JTable table, String name, Runnable activate) {
        table.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), name);
        table.getActionMap().put(name, new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { activate.run(); }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1 && event.getClickCount() == 2 && table.rowAtPoint(event.getPoint()) >= 0) {
                    activate.run();
                }
            }
        });
    }
    private void refreshIfChanged() {
        int interval = editor.configManager.getGitAutoRefreshIntervalMs();
        if (autoRefreshTimer.getDelay() != interval) {
            autoRefreshTimer.setDelay(interval);
            autoRefreshTimer.setInitialDelay(interval);
        }
        if(historyVisible)return;
        if (!editor.configManager.getGitAutoRefreshEnabled() || !panel.isShowing() || !host.isSelected(ToolWindowHost.Tab.GIT)) return;
        requestRefresh(true);
    }

    private void requestRefresh(boolean automatic) {
        if (closed) return;
        if (statusLoading) {
            if (!automatic) refreshQueued = true;
            return;
        }
        statusLoading = true;
        long request = ++statusGeneration,workspace=editor.workspaceRoots.generation();
        if (!automatic) WorkbenchStyle.message(state, "Refreshing Git status…", null);
        editor.asyncJobService.submit("Git changes refresh", token -> editor.treeGitController.loadGitChangesWorkbench(), (job, result, error) -> {
            if (closed || request != statusGeneration) return;
            statusLoading = false;
            if (refreshQueued) {
                refreshQueued = false;
                requestRefresh(false);
                return;
            }
            if(workspace!=editor.workspaceRoots.generation()){state.setText("Project changed; refresh Git.");return;}
            snapshotWorkspace=workspace;
            if (!panel.isDisplayable()) return;
            if (error != null || result == null) {
                snapshot = null; diffGeneration++; selectedDiff = null; visibleChanges.clear(); changes.setRowCount(0);
                diff.showPatch("",editor.resolveEditorFont());
                updateSelectionActions();
                WorkbenchStyle.message(state, "Git refresh failed: " + (error == null ? job.getErrorMessage() : error.getMessage()), "error");
                return;
            }
            if (automatic && Objects.equals(snapshot, result)) {if(observedDiffDirty){observedDiffDirty=false;loadDiff();}return;}
            observedDiffDirty=false;
            render(result);
        });
    }

    private void render(GitChangesWorkbenchModel.Snapshot result) {
        GitChangesWorkbenchModel.Change previous = selected();
        String selectedPath = previous == null ? null : previous.path();
        String selectedArea = selectedArea();
        File repositoryRoot = result.available() && !result.root().isBlank() ? new File(result.root()) : null;
        if (repositoryRoot != null && !Objects.equals(draftRoot, repositoryRoot)) {
            draftRoot = repositoryRoot;
            commit.setText("");
        }
        snapshot = result; diffGeneration++; selectedDiff = null; visibleChanges.clear(); changes.setRowCount(0);
        diff.showPatch(result.changes().isEmpty() ? "" : "Select a changed file to preview its diff.", editor.resolveEditorFont());
        String repoName = result.root().isBlank() ? "No Git repository" : new File(result.root()).getName();
        if (repoName.isBlank()) repoName = result.root();
        String context = result.branch().isBlank() ? repoName : repoName + " · " + result.branch();
        repository.setText(context);
        repository.setToolTipText(result.root().isBlank() ? null : result.root() + " · " + context);
        WorkbenchStyle.message(state, result.detail(), result.state() == GitChangesWorkbenchModel.State.ERROR ? "error" : null);
        WorkbenchStyle.emptyText(changeTable, result.available() ? "Working tree is clean" : result.detail());
        for (GitChangesWorkbenchModel.Change change : result.changes()) {
            // porcelain uses both status columns for untracked and ignored files
            String indexStatus = change.indexStatus();
            if (!indexStatus.isBlank() && !indexStatus.equals("Untracked") && !indexStatus.equals("Ignored")) {
                addChange("Staged", indexStatus, change);
            }
            if (!change.worktreeStatus().isBlank()) addChange("Unstaged", change.worktreeStatus(), change);
            if (change.indexStatus().isBlank() && change.worktreeStatus().isBlank()) addChange("Other", "", change);
        }
        if (selectedPath != null) {
            int match = -1;
            for (int row = 0; row < visibleChanges.size(); row++) {
                if (selectedPath.equals(visibleChanges.get(row).path())) {
                    if (match < 0) match = row;
                    if (selectedArea.equals(changes.getValueAt(row, 0))) {
                        match = row;
                        break;
                    }
                }
            }
            if (match >= 0) changeTable.setRowSelectionInterval(match, match);
        }
        if (changeTable.getSelectedRow() == -1 && changes.getRowCount() > 0) changeTable.setRowSelectionInterval(0, 0);
        updateSelectionActions();
    }

    private void addChange(String area, String status, GitChangesWorkbenchModel.Change change) {
        visibleChanges.add(change);
        changes.addRow(new Object[] {area, status, change.displayPath()});
    }

    private void loadDiff() {
        GitChangesWorkbenchModel.Change change = selected();
        long request = ++diffGeneration;
        GitChangesWorkbenchModel.Snapshot captured = snapshot;
        long workspace=snapshotWorkspace;
        selectedDiff = null;
        hunks.removeAllItems();
        updateSelectionActions();
        if (captured == null || change == null || snapshotWorkspace!=editor.workspaceRoots.generation()) {
            diff.showPatch(captured != null && !captured.changes().isEmpty() ? "Select a changed file to preview its diff." : "", editor.resolveEditorFont());
            return;
        }
        diff.showPatch("", editor.resolveEditorFont());
        WorkbenchStyle.message(state, "Loading diff…", null);
        boolean staged = selectedArea().equals("Staged");
        editor.asyncJobService.submit("Git diff: " + change.path(),
            token -> editor.treeGitController.loadWorkingCopyDiff(captured, change, staged, token),
            (job, result, error) -> {
                if (closed || request != diffGeneration || snapshot != captured || workspace!=editor.workspaceRoots.generation() || !panel.isDisplayable()) return;
                if (error != null || result == null) { WorkbenchStyle.message(state, "Diff failed: " + (error == null ? job.getErrorMessage() : error.getMessage()), "error"); return; }
                selectedDiff = result;
                hunkUpdating = true;
                hunks.addItem("Entire file");
                for (var hunk : result.hunks()) hunks.addItem(hunk);
                hunkUpdating = false;
                showFilePatch(result.available() ? result.content() : result.detail());
                WorkbenchStyle.message(state, result.available() ? result.detail() : "", null);
                updateSelectionActions();
            });
    }

    private void showFilePatch(String text) {
        int firstHunk = text.indexOf("\n@@ ");
        String preview = text.startsWith("diff --git ") && firstHunk >= 0 ? text.substring(firstHunk + 1) : text;
        diff.showPatch(preview, editor.editorUiController.resolveGitDiffFont());
    }

    private JPanel historyPage() {
        var page = new JPanel(new BorderLayout(4, 4));
        historyScroll.setMinimumSize(new java.awt.Dimension());
        historyInspector.setMinimumSize(new java.awt.Dimension());
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, historyScroll, historyInspector);
        split.setResizeWeight(0.43);
        page.add(split, BorderLayout.CENTER);
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, 4, 2)));
        actions.add(olderCommits);
        page.add(actions, BorderLayout.SOUTH);
        historyScroll.getVerticalScrollBar().addAdjustmentListener(event -> {
            var bar = historyScroll.getVerticalScrollBar();
            if (!event.getValueIsAdjusting() && bar.getValue() > 0 && bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 100) {
                javax.swing.SwingUtilities.invokeLater(() -> {
                    if (bar.getValue() > 0 && bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 100) loadOlderHistory();
                });
            }
        });
        updateHistoryActions();
        return page;
    }

    void setHistoryLimit(int count) {
        historyLimit = Math.max(1, count);
        historyPaging = new GitHistoryPaging(historyLimit);
    }

    void showHistory() {
        setHistoryVisible(true);
        loadHistory();
    }

    void setHistoryVisible(boolean visible) {
        historyVisible = visible;
        ((java.awt.CardLayout) pages.getLayout()).show(pages, visible ? "history" : "changes");
        updateSelectionActions();
    }

    private void loadOlderHistory() {
        if (!closed && historyVisible && historyJob < 0 && historyPaging.older()) {
            historyLimit = historyPaging.limit();
            loadHistory();
        }
    }

    private void loadHistory() {
        if (closed) return;
        long request = ++historyGeneration, workspace = editor.workspaceRoots.generation();
        var project = editor.treeRoot;
        int count = historyLimit;
        if (historyJob >= 0) editor.asyncJobService.cancel(historyJob);
        state.setText("Loading local history…");
        historyJob = editor.asyncJobService.submit("Git history graph",
            token -> editor.treeGitController.loadSourceControlGraph(count, token), (job, result, error) -> {
                if (closed || request != historyGeneration) return;
                historyJob = -1;
                if (workspace != editor.workspaceRoots.generation() || !Objects.equals(project, editor.treeRoot)) {
                    if (historyVisible) state.setText("Project changed. Refresh history.");
                    updateHistoryActions();
                    return;
                }
                var viewport = historyScroll.getViewport();
                var scrollPosition = viewport.getViewPosition();
                var selected = historyGraph.selectedCommit();
                boolean sameRoot = result != null && historySnapshot != null && result.root().equals(historySnapshot.root());
                historyWorkspace = workspace;
                historySnapshot = result;
                historyGraph.setSnapshot(result);
                if (error != null || result == null || !result.available()) historyPaging.failed();
                else historyPaging.received(result.rows().size());
                if (sameRoot && selected != null) historyGraph.selectCommit(selected.hash());
                if (historyGraph.selectedCommit() == null && result != null && !result.rows().isEmpty()) historyGraph.select(0);
                inspectCommit();
                if (sameRoot) javax.swing.SwingUtilities.invokeLater(() -> {
                    if (!closed && request == historyGeneration) viewport.setViewPosition(scrollPosition);
                });
                if (historyVisible) {
                    String root = result == null || result.root().isBlank() ? null : result.root();
                    repository.setText(root == null ? "Repository unavailable" : new File(root).getName());
                    repository.setToolTipText(root);
                    state.setText(error != null ? "History unavailable: " + error.getMessage()
                        : result == null ? "History unavailable" : result.detail());
                }
                updateHistoryActions();
            });
        updateHistoryActions();
    }

    static boolean usableHistory(GitGraphModel.Snapshot snapshot, long expectedWorkspace, long currentWorkspace) {
        return snapshot != null && snapshot.available() && !snapshot.root().isBlank() && expectedWorkspace == currentWorkspace;
    }

    private void updateHistoryActions() {
        boolean ready = historyJob < 0 && usableHistory(historySnapshot, historyWorkspace, editor.workspaceRoots.generation());
        boolean canLoadOlder = ready && historyPaging.hasMore();
        olderCommits.setVisible(canLoadOlder);
        olderCommits.setEnabled(canLoadOlder);
    }

    private void inspectCommit() {
        var commit = historyGraph.selectedCommit();
        boolean ready = commit != null && editor.configManager.getGitDiffsEnabled()
            && usableHistory(historySnapshot, historyWorkspace, editor.workspaceRoots.generation());
        if (!ready) {
            historyInspector.removeAll();
            commitInspector = null;
        } else {
            File root = new File(historySnapshot.root());
            if (commitInspector == null || !root.equals(commitInspector.repository())) {
                historyInspector.removeAll();
                commitInspector = new GitComparisonPanel(editor, "Selected commit diff", root, root.getAbsolutePath());
                historyInspector.add(commitInspector);
                editor.editorUiController.applyUiTheme(commitInspector);
                editor.editorUiController.applyUiFont(commitInspector);
            }
            commitInspector.inspect(commit);
        }
        historyInspector.revalidate();
        historyInspector.repaint();
    }

    private GitChangesWorkbenchModel.Change selected() {
        int row = changeTable.getSelectedRow();
        return row < 0 || row >= visibleChanges.size() ? null : visibleChanges.get(row);
    }

    private String selectedArea() {
        int row = changeTable.getSelectedRow();
        return row < 0 || row >= changes.getRowCount() ? "" : (String) changes.getValueAt(row, 0);
    }

    private void updateSelectionActions() {
        boolean available = root() != null && snapshot.available();
        var change = selected();
        boolean selected = available && change != null;
        openFile.setVisible(selected);
        openFile.setEnabled(selected);
        selectedFile.setText(selected ? change.displayPath() : " ");
        selectedFile.setToolTipText(selected ? change.displayPath() : null);
        boolean staged = selectedArea().equals("Staged");
        stageChange.setText(staged ? "Unstage" : "Stage");
        boolean staging = selected && !hunkWorking && editor.configManager.getGitStagingEnabled()
            && (staged || selectedArea().equals("Unstaged"));
        stageChange.setVisible(selected && editor.configManager.getGitStagingEnabled() && (staged || selectedArea().equals("Unstaged")));
        stageChange.setEnabled(staging);
        stageHunk.setText(staged ? "Unstage Hunk" : "Stage Hunk");
        stageHunk.setEnabled(staging && selectedDiff != null
            && GitHunkNavigation.patchAt(selectedDiff.content(), hunks.getSelectedIndex() - 1) != null);
        boolean hasHunks = selected && selectedDiff != null && hunks.getItemCount() > 1;
        showHunks.setVisible(hasHunks);
        hunkActions.setVisible(hasHunks && showHunks.isSelected());
        revertChange.setEnabled(!historyVisible && selected && !hunkWorking && !staged);
        updateCommitAction();
    }

    private void updateCommitAction() {
        boolean hasStaged = root() != null && snapshot.available() && visibleChanges.stream().anyMatch(change ->
            !change.indexStatus().isBlank() && !List.of("Untracked", "Ignored").contains(change.indexStatus()));
        commitActions.setVisible(hasStaged);
        commitButton.setEnabled(hasStaged && !hunkWorking && !commit.getText().isBlank());
    }

    private void openSelectedChange() {
        if (openFile.isEnabled()) open();
    }

    private void toggleStage() {
        if (selectedArea().equals("Staged")) unstage();
        else stage();
    }

    private File root() { return snapshot == null || snapshotWorkspace!=editor.workspaceRoots.generation() || snapshot.root().isBlank() ? null : new File(snapshot.root()); }

    private void open() {
        GitChangesWorkbenchModel.Change change = selected(); File root = root();
        if (change == null || root == null) { message("Select a changed file."); return; }
        editor.openFileAsync(root.toPath().resolve(change.path()).toFile(),
            error -> message(error == null ? "Opened " + change.path() : "Open failed: " + error.getMessage()));
    }

    private void stage() { runForSelection("Stage", (root, change) -> editor.treeGitController.changeWorkingCopyFile(root, change.path(), false, false)); }
    private void unstage() { runForSelection("Unstage", (root, change) -> editor.treeGitController.changeWorkingCopyFile(root, change.path(), true, false)); }
    private boolean approvedAgentRoot(File root){return !editor.agentOwnsEditor()||root!=null&&editor.agentDelegation().uiAllowed(AgentUiPermission.VCS)&&root.toPath().toAbsolutePath().normalize().equals(editor.workspaceController.activeRoot());}
    private void revert() {
        GitChangesWorkbenchModel.Change change = selected();
        if (change == null) { message("Select a changed file."); return; }
        if(!approvedAgentRoot(root())){message("Agent repository action requires this project's VCS approval.");return;}
        if (editor.agentOwnsEditor() || FileConfirmationDialog.confirm(javax.swing.SwingUtilities.getWindowAncestor(panel) instanceof java.awt.Window owner ? owner : editor,
            editor, "Revert changes?", change.displayPath(), "Reverting discards the working-tree changes in this file.", "Revert File")) {
            runForSelection("Revert", (root, selected) -> editor.treeGitController.changeWorkingCopyFile(root, selected.path(), false, true));
        }
    }

    private void stageHunk() {
        var change = selected();
        var captured = snapshot;
        if (!stageHunk.isEnabled() || change == null || !approvedAgentRoot(root())) return;
        boolean staged = selectedArea().equals("Staged");
        String patch = selectedDiff.content();
        int index = hunks.getSelectedIndex() - 1;
        hunkWorking = true;
        updateSelectionActions();
        editor.asyncJobService.submit(staged ? "Unstage Git hunk" : "Stage Git hunk",
            token -> editor.treeGitController.stageWorkingCopyHunk(captured, change, staged, patch, index, token),
            (job, result, error) -> {
                hunkWorking = false;
                if (closed) return;
                updateSelectionActions();
                message(error == null && result != null ? result : job.getErrorMessage());
            });
    }

    private void runForSelection(String label, GitAction action) {
        GitChangesWorkbenchModel.Change change = selected(); File root = root();
        if (change == null || root == null) { message("Select a changed file."); return; }
        if(!approvedAgentRoot(root)){message("Agent repository action requires this project's VCS approval.");return;}
        message(action.run(root, change));
    }

    private void commit() {
        if (!commitButton.isEnabled()) return;
        File root = root();
        if (root == null) { message("Repository is unavailable."); return; }
        if(!approvedAgentRoot(root)){message("Agent repository action requires this project's VCS approval.");return;}
        String result = editor.treeGitController.runGitCommit(root, commit.getText(), false);
        if (result.startsWith("Commit complete")) commit.setText("");
        message(result);
    }

    // Agent actions (AgentGitActions) drive the same table, buttons and field a person uses.
    private String lastResult = "";
    JTable agentTable() { return changeTable; }
    javax.swing.JTextField agentCommitField() { return commit; }
    JButton agentStageButton() { return stageChange; }
    JButton agentCommitButton() { return commitButton; }
    boolean agentReady() { return snapshot != null && !statusLoading && !refreshQueued && !hunkWorking; }
    String agentLastResult() { return lastResult; }
    void agentShowWorkingCopy() { if (historyVisible) setHistoryVisible(false); requestRefresh(false); }
    /** The row showing path in area ("Staged" or "Unstaged"), or -1. */
    int agentRow(String path, String area) {
        for (int row = 0; row < visibleChanges.size(); row++)
            if (visibleChanges.get(row).path().equals(path) && area.equals(changes.getValueAt(row, 0))) return row;
        return -1;
    }
    // For AgentGitActions log: the History page's graph and the commits it loaded.
    long agentHistoryGeneration() { return historyGeneration; }
    boolean agentHistoryLoaded() { return historyJob < 0 && historySnapshot != null; }
    GitGraphModel.Snapshot agentHistory() { return historySnapshot; }
    javax.swing.JComponent agentHistoryGraph() { return historyGraph; }
    void agentShowHistory(int count) { setHistoryLimit(count); showHistory(); }

    java.util.List<String> agentPaths(String area) {
        var paths = new java.util.ArrayList<String>();
        for (int row = 0; row < visibleChanges.size(); row++) if (area.equals(changes.getValueAt(row, 0))) paths.add(visibleChanges.get(row).path());
        return paths;
    }

    private void message(String result) {
        lastResult = result == null ? "" : result;
        editor.showMessage(result);
        WorkbenchStyle.message(state, result, null);
        refresh();
    }
    private static JButton button(String text, Runnable action) { JButton button = FlatWorkbenchControls.button(text); button.addActionListener(event -> action.run()); return button; }
    @FunctionalInterface private interface GitAction { String run(File root, GitChangesWorkbenchModel.Change change); }
}
