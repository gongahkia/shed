package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;

final class TasksToolPanel implements ToolWindowHost.ToolSurface {
    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final DefaultListModel<String> taskNames = new DefaultListModel<>();
    private final JList<String> tasks = new JList<>(taskNames);
    private final Map<String, TaskService.WorkspaceTask> taskByName = new LinkedHashMap<>();
    private final JTextField name = FlatWorkbenchControls.textField("Build");
    private final JTextField command = FlatWorkbenchControls.textField("make build");
    private final DefaultTableModel jobs = new DefaultTableModel(new Object[] {"ID", "Status", "Task", "Duration"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable jobTable = new JTable(jobs);
    private final JTextArea output = new JTextArea(6, 0);
    private final JLabel state = new JLabel();
    private final JButton cancel = button("Cancel", this::cancelJob);
    private JButton run, edit;
    private JPanel form;
    private boolean addingTask;
    private final java.util.Set<Integer> cancelling = new java.util.HashSet<>();
    private Integer displayedJob;
    private boolean refreshing;

    TasksToolPanel(Texteditor editor, ToolWindowHost host) {
        this.editor = editor;
        panel.setBorder(BorderFactory.createEmptyBorder(5, 7, 7, 7));
        form = toolbar();
        form.setVisible(false);
        panel.add(form, BorderLayout.NORTH);
        panel.add(content(), BorderLayout.CENTER);
        panel.add(state, BorderLayout.SOUTH);
        AccessibilitySupport.describe(state, "Task status", "Saved task count, background progress, completion and cancellation.");
        AccessibilitySupport.describe(tasks, "Workspace tasks", "Select a task; Run starts it explicitly. Opening the panel does not execute commands.");
        AccessibilitySupport.describe(jobTable, "Task jobs", "Select a job to read its output. Only a running job can be cancelled.");
        AccessibilitySupport.describe(output, "Task output", "Output of the selected job. Background refresh preserves your reading position.");
        AccessibilitySupport.describe(cancel, "Cancel selected task job", "Stop the selected running task and its tracked child processes.");
        cancel.setEnabled(false);
        output.setEditable(false);
        WorkbenchStyle.emptyText(tasks, "No saved tasks");
        WorkbenchStyle.emptyText(jobTable, "Run a task to see its progress");
        jobTable.getSelectionModel().addListSelectionListener(event -> { if (!refreshing && !event.getValueIsAdjusting()) { showOutput(); updateCancellation(); } });
        tasks.addListSelectionListener(event -> {
            if (refreshing || event.getValueIsAdjusting()) return;
            if (!addingTask) loadTask();
            updateTaskActions();
        });
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { tasks.requestFocusInWindow(); }

    private JPanel toolbar() {
        JPanel panel = new JPanel(new BorderLayout(12, 0));
        JPanel fields = new JPanel(new GridLayout(1, 2, 12, 0));
        fields.add(field("Name", name)); fields.add(field("Command", command));
        panel.add(fields, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(button("Save Task", this::saveTask));
        actions.add(button("Cancel Edit", () -> { form.setVisible(false); addingTask = false; }));
        panel.add(actions, BorderLayout.EAST);
        return panel;
    }

    private JPanel field(String title, JTextField input) {
        JPanel panel = new JPanel(new BorderLayout(6, 0));
        JLabel label = new JLabel(title); label.setLabelFor(input);
        panel.add(label, BorderLayout.WEST); panel.add(input, BorderLayout.CENTER);
        return panel;
    }

    private java.awt.Component content() {
        JPanel left = new JPanel(new BorderLayout(3, 3));
        left.setBorder(BorderFactory.createTitledBorder("Workspace Tasks"));
        left.add(new JScrollPane(tasks), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 3));
        actions.add(run = button("Run", this::runTask));
        actions.add(button("New Task…", () -> showForm(true)));
        actions.add(edit = button("Edit…", () -> showForm(false)));
        actions.add(FlatWorkbenchControls.more(
            FlatWorkbenchControls.menuItem("Dry Run", this::dryRun),
            FlatWorkbenchControls.menuItem("Remove", this::removeTask),
            FlatWorkbenchControls.menuItem("Refresh", this::refresh)));
        left.add(actions, BorderLayout.SOUTH);

        JPanel rightTop = new JPanel(new BorderLayout(3, 3));
        rightTop.setBorder(BorderFactory.createTitledBorder("Jobs"));
        JScrollPane jobScroll = readableScroll(jobTable, () -> Math.max(WorkbenchStyle.px(80),
            jobTable.getTableHeader().getPreferredSize().height + jobTable.getRowHeight()));
        rightTop.add(jobScroll, BorderLayout.CENTER);
        JPanel jobActions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 3));
        jobActions.add(cancel);
        jobActions.add(button("Open Results", () -> message(editor.openQuickfixList())));
        rightTop.add(jobActions, BorderLayout.SOUTH);
        output.setBorder(BorderFactory.createTitledBorder("Selected Task Output"));
        JScrollPane outputScroll = readableScroll(output, () -> Math.max(WorkbenchStyle.px(100),
            output.getInsets().top + output.getInsets().bottom + output.getFontMetrics(output.getFont()).getHeight() * 3));
        JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, rightTop, outputScroll) {
            @Override public void doLayout() {
                super.doLayout();
                int minimum = rightTop.getMinimumSize().height;
                int maximum = getHeight() - getDividerSize() - outputScroll.getMinimumSize().height;
                if (maximum >= minimum) {
                    int readable = Math.max(minimum, Math.min(maximum, getDividerLocation()));
                    if (readable != getDividerLocation()) { setDividerLocation(readable); super.doLayout(); }
                }
            }
        };
        right.setResizeWeight(0.48);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.28);
        return split;
    }

    private JScrollPane readableScroll(javax.swing.JComponent content, java.util.function.IntSupplier height) {
        return new JScrollPane(content) {
            @Override public java.awt.Dimension getMinimumSize() {
                var border = getInsets();
                return new java.awt.Dimension(0, height.getAsInt() + border.top + border.bottom);
            }
        };
    }

    @Override public void refresh() {
        if (refreshing) return;
        refreshing = true;
        Integer selectedJob = selectedJob();
        try {
            File root = editor.resolveTaskProjectRoot();
            TaskService.TaskLoadResult loaded = editor.taskService.loadWorkspaceTasks(root);
            String selected = tasks.getSelectedValue();
            var available = loaded.isValid() ? editor.jobQuickfixController.effectiveWorkspaceTasks(root, loaded) : Map.<String, TaskService.WorkspaceTask>of();
            List<String> nextNames = List.copyOf(available.keySet());
            taskByName.clear(); taskByName.putAll(available);
            if (!java.util.Collections.list(taskNames.elements()).equals(nextNames)) {
                taskNames.clear(); taskNames.addAll(nextNames); tasks.setSelectedValue(selected, true);
            }
            jobs.setRowCount(0);
            int running = 0, failed = 0;
            for (AsyncJobService.JobSnapshot job : editor.asyncJobService.list()) {
                if (!job.getDescription().startsWith("task ")) continue;
                if (job.getStatus() == AsyncJobService.Status.RUNNING) running++;
                else cancelling.remove(job.getId());
                Integer exitCode = editor.jobQuickfixController.taskExitCodeForPanel(job.getId());
                boolean commandFailed = exitCode != null && exitCode != 0;
                if (job.getStatus() == AsyncJobService.Status.FAILED || commandFailed) failed++;
                Long done = job.getFinishedAtMillis();
                long duration = Math.max(0L, (done == null ? System.currentTimeMillis() : done) - job.getStartedAtMillis());
                String status = cancelling.contains(job.getId()) ? "cancelling" : commandFailed ? "failed · exit " + exitCode : job.getStatus().name().toLowerCase(java.util.Locale.ROOT);
                jobs.addRow(new Object[] {job.getId(), status, job.getDescription(), duration + " ms"});
                if (java.util.Objects.equals(selectedJob, job.getId())) jobTable.setRowSelectionInterval(jobs.getRowCount() - 1, jobs.getRowCount() - 1);
            }
            if (!loaded.isValid()) WorkbenchStyle.message(state, "Task file error: " + String.join("; ", loaded.diagnostics()), "error");
            else WorkbenchStyle.message(state, taskNames.isEmpty()
                ? "Save a workspace command, then select Run. Use jobs to review output."
                : taskNames.size() + " saved tasks · " + running + " running · " + failed + " failed", failed > 0 ? "error" : null);
        } finally { refreshing = false; }
        updateTaskActions(); showOutput(); updateCancellation();
    }

    private void updateTaskActions() {
        boolean selected = tasks.getSelectedValue() != null;
        run.setEnabled(selected);
        edit.setVisible(selected && !selectedImportedTask());
    }

    private void showForm(boolean create) {
        addingTask = create;
        if (create) {
            name.setText("");
            command.setText("");
            name.setEditable(true);
            command.setEditable(true);
        } else loadTask();
        form.setVisible(true);
        if (create) name.requestFocusInWindow();
        else command.requestFocusInWindow();
    }

    private Integer selectedJob() {
        int row = jobTable.getSelectedRow();
        return row < 0 || row >= jobs.getRowCount() ? null : (Integer) jobs.getValueAt(row, 0);
    }

    private void updateCancellation() {
        Integer id = selectedJob();
        var job = id == null ? null : editor.asyncJobService.get(id);
        cancel.setEnabled(job != null && job.getStatus() == AsyncJobService.Status.RUNNING && !cancelling.contains(id));
    }

    private void loadTask() {
        TaskService.WorkspaceTask task = taskByName.get(tasks.getSelectedValue());
        if (task == null) return;
        name.setText(task.name()); command.setText(task.command());
        boolean editable = !task.hasDirectArguments();
        name.setEditable(editable); command.setEditable(editable);
    }

    private void saveTask() {
        if (!addingTask && selectedImportedTask()) { message("Imported VS Code tasks are session-only; edit tasks.json or create a separate Shed task."); return; }
        String taskName = name.getText().trim();
        String result = editor.saveProjectTask(editor.resolveTaskProjectRoot(), taskName, command.getText());
        message(result);
        if (result.startsWith("Saved task '")) {
            addingTask = false;
            form.setVisible(false);
            tasks.setSelectedValue(taskName, true);
        } else WorkbenchStyle.message(state, result, "error");
    }

    private void removeTask() {
        String selected = tasks.getSelectedValue();
        if (selected == null) { message("Select a task."); return; }
        if (selectedImportedTask()) { message("Imported VS Code tasks are session-only and were not removed."); return; }
        if (JOptionPane.showConfirmDialog(panel, "Remove task '" + selected + "'?", "Remove Task", JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) message(editor.removeProjectTask(editor.resolveTaskProjectRoot(), selected));
    }

    private void runTask() { run(false); }
    private void dryRun() { run(true); }
    private void run(boolean dry) {
        String selected = tasks.getSelectedValue();
        if (selected == null) { message("Select a task."); return; }
        TaskService.TaskLoadResult loaded = editor.taskService.loadWorkspaceTasks(editor.resolveTaskProjectRoot());
        int previousId = editor.asyncJobService.list().stream().mapToInt(AsyncJobService.JobSnapshot::getId).max().orElse(0);
        message(editor.jobQuickfixController.runTaskForPanel(selected, editor.resolveTaskProjectRoot(),
            editor.jobQuickfixController.effectiveWorkspaceTasks(editor.resolveTaskProjectRoot(), loaded), dry));
        for (int row = 0; row < jobs.getRowCount(); row++) {
            if ((Integer) jobs.getValueAt(row, 0) > previousId) { jobTable.setRowSelectionInterval(row, row); break; }
        }
    }

    private void cancelJob() {
        int row = jobTable.getSelectedRow();
        if (row < 0) { message("Select a job."); return; }
        Integer id = selectedJob();
        String result = editor.cancelJob(String.valueOf(id));
        if (result.startsWith("Cancellation sent")) cancelling.add(id);
        message(result);
    }

    private void showOutput() {
        Integer id = selectedJob();
        if (id == null) { updateCancellation(); return; }
        String text = editor.jobQuickfixController.taskOutputForPanel(id);
        var job = editor.asyncJobService.get(id);
        if (text.isEmpty() && job != null) text = switch (job.getStatus()) {
            case RUNNING -> "Running… output will appear when this task finishes.";
            case CANCELLED -> "Task cancelled. No completed output was retained.";
            case FAILED -> "Task failed: " + job.getErrorMessage();
            case SUCCEEDED -> editor.jobQuickfixController.taskExitCodeForPanel(id) == null
                ? "Finishing task output…" : "Task completed without output.";
        };
        ToolOutput.update(output, text, !java.util.Objects.equals(displayedJob, id));
        displayedJob = id;
    }

    private void message(String result) { editor.showMessage(result); refresh(); }
    private boolean selectedImportedTask() {
        TaskService.WorkspaceTask task = taskByName.get(tasks.getSelectedValue());
        return task != null && task.hasDirectArguments();
    }
    private static JButton button(String text, Runnable action) { JButton button = FlatWorkbenchControls.button(text); button.setName("tasks." + text.toLowerCase(java.util.Locale.ROOT).replace(' ', '.')); button.addActionListener(event -> action.run()); return button; }
}
