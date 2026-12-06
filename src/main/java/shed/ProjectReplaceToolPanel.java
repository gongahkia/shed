package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

final class ProjectReplaceToolPanel implements ToolWindowHost.ToolSurface {
    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final JTextField replacement = FlatWorkbenchControls.textField("Leave empty to remove matches");
    private final JComboBox<String> scope = new JComboBox<>(new String[] {"workspace", "current-file"});
    private final DefaultTableModel files = new DefaultTableModel(new Object[] {"Apply", "File", "Matches"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return column == 0; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
    };
    private final DefaultTableModel matches = new DefaultTableModel(new Object[] {"Apply", "Location", "Preview"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return column == 0; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
    };
    private final JTable fileTable = new JTable(files) {
        @Override public String getToolTipText(java.awt.event.MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            return row >= 0 && row < visibleFiles.size() ? visibleFiles.get(row).path().toString() : null;
        }
    };
    private final JTable matchTable = new JTable(matches);
    private final JTextArea detail = new JTextArea();
    private WorkspaceReplaceService.Plan plan;
    private List<WorkspaceReplaceService.FilePlan> visibleFiles = List.of();
    private List<WorkspaceReplaceService.MatchPlan> visibleMatches = List.of();
    private boolean refreshing;
    private boolean previewPending = true;
    private final Timer debounce = new Timer(350, event -> preview());
    private final JLabel activity = new JLabel();
    private final JButton previewAction = button("Preview", this::previewOrCancel);
    private final JButton apply = button("Apply Selected…", this::apply);

    ProjectReplaceToolPanel(Texteditor editor) {
        this.editor = editor;
        debounce.setRepeats(false);
        panel.setName("workspaceReplace");
        WorkbenchStyle.emptyText(fileTable, "Preview a replacement to review files");
        WorkbenchStyle.emptyText(matchTable, "Select a file to review its matches");
        var scopeRenderer = new DefaultListCellRenderer();
        scope.setRenderer((list, value, index, selected, focused) -> scopeRenderer.getListCellRendererComponent(
            list, "current-file".equals(value) ? "Current file" : "Workspace", index, selected, focused));
        scope.getAccessibleContext().setAccessibleName("Replacement scope");
        panel.add(toolbar(), BorderLayout.NORTH);
        panel.add(content(), BorderLayout.CENTER);
        panel.add(actions(), BorderLayout.SOUTH);
        refreshAppearance();
        detail.setEditable(false);
        replacement.addActionListener(event -> preview());
        replacement.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { invalidatePreview(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { invalidatePreview(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { invalidatePreview(); }
        });
        matchTable.getSelectionModel().addListSelectionListener(event -> {
            if (!refreshing && !event.getValueIsAdjusting() && matchTable.getSelectedRow() >= 0 && matchTable.getSelectedRow() < visibleMatches.size()) {
                var match = visibleMatches.get(matchTable.getSelectedRow());
                String path = fileTable.getSelectedRow() >= 0 ? visibleFiles.get(fileTable.getSelectedRow()).path() + "\n\n" : "";
                detail.setText(path + "Line " + match.line() + ", column " + match.column() + "\n\n" + match.preview()); detail.setCaretPosition(0);
            }
        });
        fileTable.getSelectionModel().addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) refreshMatches(); });
        files.addTableModelListener(event -> { if (!refreshing && event.getColumn() == 0) updateFile(event.getFirstRow()); });
        matches.addTableModelListener(event -> { if (!refreshing && event.getColumn() == 0) updateMatch(event.getFirstRow()); });
        scope.addActionListener(event -> {
            if (refreshing) return;
            message(editor.workspaceReplaceCoordinator().setForPanel("project.replace.scope", String.valueOf(scope.getSelectedItem())));
            invalidatePreview();
        });
    }

    @Override public void refreshAppearance() {
        SearchControlMetrics.apply(panel, editor);
        fileTable.setRowHeight(UiZoom.scale(40, editor.configManager.getUiZoom()));
        matchTable.setRowHeight(UiZoom.scale(40, editor.configManager.getUiZoom()));
        for (JTable table : List.of(fileTable, matchTable)) {
            table.setFont(editor.resolveUiFont()); table.getTableHeader().setFont(editor.resolveUiFont());
            table.getColumnModel().getColumn(0).setMaxWidth(UiZoom.scale(60, editor.configManager.getUiZoom()));
        }
        fileTable.getColumnModel().getColumn(2).setMaxWidth(UiZoom.scale(75, editor.configManager.getUiZoom()));
        detail.setFont(editor.resolveUiFont());
        detail.setLineWrap(true); detail.setWrapStyleWord(true);
    }
    @Override public JPanel component() { return panel; }
    @Override public void focus() { replacement.requestFocusInWindow(); }
    @Override public void close() { debounce.stop(); }

    private JPanel toolbar() {
        JPanel controls = new JPanel(new BorderLayout(6, 6)) {
            @Override public Dimension getMinimumSize() {
                return new Dimension(super.getMinimumSize().width, getPreferredSize().height);
            }
        };
        JPanel field = new JPanel(new BorderLayout(6, 0));
        var label = new JLabel("Replace with");
        label.setLabelFor(replacement);
        field.add(label, BorderLayout.WEST);
        field.add(replacement, BorderLayout.CENTER);
        controls.add(field, BorderLayout.NORTH);
        JPanel options = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, 8, 3)));
        options.add(scope);
        controls.add(options, BorderLayout.CENTER);
        controls.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { options.revalidate(); }
        });
        return controls;
    }

    void invalidatePreview() {
        if (refreshing) return;
        debounce.stop();
        previewPending = true;
        editor.workspaceReplaceCoordinator().invalidateForPanel();
        updatePreviewAction(editor.workspaceReplaceCoordinator().activityForPanel());
        schedulePreview();
    }

    void schedulePreview() {
        if (previewPending && editor.toolWindowHost.isSelected(ToolWindowHost.Tab.REPLACE)
            && editor.toolWindowHost.searchPanel().hasQuery()
            && !editor.workspaceReplaceCoordinator().activityForPanel().applying()) debounce.restart();
    }

    void popupDismissed() {
        debounce.stop();
        var controller = editor.workspaceReplaceCoordinator();
        if (controller.activityForPanel().previewing()) {
            controller.cancelForPanel();
            previewPending = true;
        }
    }

    private java.awt.Component content() {
        var filesPane = section("Files", new JScrollPane(fileTable));
        var matchesPane = section("Matches", new JScrollPane(matchTable));
        var review = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, filesPane, matchesPane);
        review.setResizeWeight(0.38);
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, review, section("Preview", new JScrollPane(detail)));
        split.setResizeWeight(0.68);
        return split;
    }

    private static JPanel section(String title, JScrollPane scroll) {
        var content = new JPanel(new BorderLayout(0, 5));
        content.setBorder(BorderFactory.createEmptyBorder(3, 4, 4, 4));
        content.add(new JLabel(title), BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.setPreferredSize(new Dimension(1, 1));
        return content;
    }

    private JPanel actions() {
        var buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(previewAction);
        buttons.add(apply);
        var footer = new JPanel(new BorderLayout(0, 6));
        footer.add(activity, BorderLayout.NORTH);
        footer.add(buttons, BorderLayout.CENTER);
        activity.putClientProperty("html.disable", true);
        activity.addPropertyChangeListener("text", event -> activity.setToolTipText(activity.getText()));
        AccessibilitySupport.describe(activity, "Replacement activity", "Preview progress, cancellation and reviewed replacement results.");
        return footer;
    }

    private void updatePreviewAction(WorkspaceReplaceCoordinator.PanelActivity progress) {
        previewAction.setText(progress.previewing() ? "Cancel Preview" : "Preview");
        previewAction.setVisible(progress.previewing() || !progress.applying() && plan == null
            && editor.toolWindowHost.searchPanel().hasQuery());
    }

    @Override public void refresh() {
        int selectedFile = fileTable.getSelectedRow() >= 0 && fileTable.getSelectedRow() < visibleFiles.size()
            ? visibleFiles.get(fileTable.getSelectedRow()).fileId() : -1;
        int selectedMatch = matchTable.getSelectedRow() >= 0 && matchTable.getSelectedRow() < visibleMatches.size()
            ? visibleMatches.get(matchTable.getSelectedRow()).matchId() : -1;
        refreshing = true;
        try {
            WorkspaceReplaceCoordinator controller = editor.workspaceReplaceCoordinator();
            ProjectReplacePolicy policy = controller.policyForPanel();
            var progress = controller.activityForPanel();
            WorkbenchStyle.message(activity, progress.message(), progress.failed() ? "error" : null);
            scope.setSelectedItem(policy.scope());
            plan = controller.planForPanel();
            updatePreviewAction(progress);
            apply.setText(policy.enabled() ? "Apply Selected…" : "Review and Apply…");
            apply.setEnabled(!progress.previewing() && !progress.applying() && plan != null
                && !plan.truncated() && plan.selectedMatchCount() > 0);
            files.setRowCount(0); visibleFiles = plan == null ? List.of() : plan.files();
            for (WorkspaceReplaceService.FilePlan file : visibleFiles) {
                String label = file.path().getFileName().toString();
                if (visibleFiles.stream().filter(other -> other.path().getFileName().equals(file.path().getFileName())).count() > 1)
                    label += " — " + file.path().getParent();
                files.addRow(new Object[] {file.selectedMatchCount() > 0, label, file.selectedMatchCount()});
            }
            int fileRow = 0;
            for (int index = 0; index < visibleFiles.size(); index++) if (visibleFiles.get(index).fileId() == selectedFile) fileRow = index;
            if (!visibleFiles.isEmpty()) fileTable.setRowSelectionInterval(fileRow, fileRow);
            renderMatches();
            for (int index = 0; index < visibleMatches.size(); index++)
                if (visibleMatches.get(index).matchId() == selectedMatch) matchTable.setRowSelectionInterval(index, index);
            WorkspaceReplaceService.ApplyResult result = controller.lastApplyResultForPanel();
            if (result != null) ToolOutput.update(detail, renderResult(result), false);
            else if (plan == null) ToolOutput.update(detail, "", false);
            else ToolOutput.update(detail, (visibleFiles.isEmpty() ? "" : visibleFiles.get(fileRow).path() + "\n\n") + renderPlan(plan), selectedFile < 0);
            if (!progress.applying() && !progress.previewing() && plan == null) schedulePreview();
        } finally { refreshing = false; }
    }

    private void refreshMatches() {
        if (refreshing) return;
        refreshing = true;
        try {
            renderMatches();
            if (plan != null && fileTable.getSelectedRow() >= 0) {
                ToolOutput.update(detail, visibleFiles.get(fileTable.getSelectedRow()).path() + "\n\n" + renderPlan(plan), true);
            }
        } finally { refreshing = false; }
    }

    private void renderMatches() {
        int row = fileTable.getSelectedRow();
        WorkspaceReplaceService.FilePlan file = row < 0 || row >= visibleFiles.size() ? null : visibleFiles.get(row);
        visibleMatches = file == null ? List.of() : file.matches();
        matches.setRowCount(0);
        for (WorkspaceReplaceService.MatchPlan match : visibleMatches) {
            matches.addRow(new Object[] {match.selected(), match.line() + ":" + match.column(), match.preview()});
        }
    }

    void preview() {
        debounce.stop();
        if (!panel.isShowing() || editor.closingDown || !editor.toolWindowHost.isSelected(ToolWindowHost.Tab.REPLACE)) return;
        if (editor.workspaceReplaceCoordinator().activityForPanel().applying()) return;
        if (!editor.toolWindowHost.searchPanel().hasQuery()) return;
        previewPending = false;
        try {
            var query = editor.toolWindowHost.searchPanel().request();
            var controller = editor.workspaceReplaceCoordinator();
            String result = controller.previewForPanel(query, replacement.getText());
            if (!controller.activityForPanel().previewing()) WorkbenchStyle.message(activity, result, "error");
        } catch (IllegalArgumentException error) {
            WorkbenchStyle.message(activity, "Invalid search: " + error.getMessage(), "error");
        }
    }
    private void previewOrCancel() {
        var controller = editor.workspaceReplaceCoordinator();
        if (controller.activityForPanel().previewing()) {
            debounce.stop();
            previewPending = false;
            message(controller.cancelForPanel());
        } else {
            preview();
        }
    }

    private void apply() {
        if (!apply.isEnabled() || plan == null) return;
        var controller = editor.workspaceReplaceCoordinator();
        long revision = controller.planRevisionForPanel();
        boolean allowThisBatch = !controller.policyForPanel().enabled();
        long selectedFiles = plan.files().stream().filter(file -> file.selectedMatchCount() > 0).count();
        String action = plan.replacement().isEmpty() ? "Remove " : "Replace ";
        String warning = action + plan.selectedMatchCount() + " selected match(es) across " + selectedFiles + " file(s)?\n"
            + "Files changed since preview will be skipped."
            + (allowThisBatch ? "\nThis confirmation allows writing this batch only." : "");
        String[] options = {"Apply", "Cancel"};
        if (JOptionPane.showOptionDialog(panel, warning, "Apply Project Replace", JOptionPane.DEFAULT_OPTION,
            JOptionPane.WARNING_MESSAGE, null, options, options[1]) != 0 || !panel.isShowing()) return;
        String result = controller.applyForPanel(revision, allowThisBatch);
        if (!controller.activityForPanel().applying()) WorkbenchStyle.message(activity, result, "error");
    }

    private void updateFile(int row) {
        if (row < 0 || row >= visibleFiles.size()) return;
        boolean selected = Boolean.TRUE.equals(files.getValueAt(row, 0));
        editor.workspaceReplaceCoordinator().selectFileForPanel(visibleFiles.get(row).fileId(), selected);
        refresh();
    }

    private void updateMatch(int row) {
        if (row < 0 || row >= visibleMatches.size()) return;
        boolean selected = Boolean.TRUE.equals(matches.getValueAt(row, 0));
        editor.workspaceReplaceCoordinator().selectMatchForPanel(visibleMatches.get(row).matchId(), selected);
        refresh();
    }

    private void message(String result) { editor.showMessage(result); refresh(); }
    private static JButton button(String text, Runnable action) { JButton button = FlatWorkbenchControls.button(text); button.addActionListener(event -> action.run()); return button; }
    private static String renderPlan(WorkspaceReplaceService.Plan plan) {
        return plan.truncated() ? "Preview limit reached. Narrow the search to apply replacements."
            : plan.selectedMatchCount() + " selected match(es)";
    }
    private static String renderResult(WorkspaceReplaceService.ApplyResult result) {
        StringBuilder text = new StringBuilder(result.message()).append('\n');
        for (WorkspaceReplaceService.FileResult file : result.files()) text.append(file.state().name().toLowerCase()).append("  ")
            .append(file.path()).append("  ").append(file.message()).append('\n');
        return text.toString();
    }
}
