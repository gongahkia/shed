package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

final class PerformanceDiagnosticsDialog extends JDialog {
    private final Texteditor editor;
    private final PerfService perf;
    private final DiagnosticLog diagnosticLog;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel timingStatus = new JLabel();
    private final JLabel logStatus = new JLabel();
    private final JTextArea timingDetails = details(3);
    private final JTextArea slowEdits = details(8);
    private final JTextArea logDetails = details(6);
    private final Rows timingRows = new Rows("Metric", "Samples", "Last", "Average", "p95", "Max");
    private final Rows logRows = new Rows("Time (UTC)", "Severity", "Subsystem", "Context");
    private final JTable timings = table(timingRows, 240, 72, 72, 72, 72, 72);
    private final JTable entries = table(logRows, 180, 70, 130, 280);
    private final javax.swing.JButton benchmark = FlatWorkbenchControls.button("Run workspace benchmark", WorkbenchIcons.PLAY);
    private final javax.swing.JButton copy = FlatWorkbenchControls.button("Copy details", WorkbenchIcons.COPY);
    private List<PerfService.Timing> metrics = List.of();
    private DiagnosticLog.Snapshot log;
    private int logJob = -1;
    private long generation;

    static void showFor(Texteditor editor, boolean showLog) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showFor(editor, showLog));
            return;
        }
        for (var window : editor.getOwnedWindows()) {
            if (window instanceof PerformanceDiagnosticsDialog dialog && dialog.isDisplayable()) {
                dialog.tabs.setSelectedIndex(showLog ? 2 : 0);
                dialog.refresh();
                dialog.toFront();
                return;
            }
        }
        var dialog = new PerformanceDiagnosticsDialog(editor, showLog);
        dialog.setVisible(true);
        dialog.refresh();
    }

    private PerformanceDiagnosticsDialog(Texteditor editor, boolean showLog) {
        super(editor, "Performance Diagnostics", false);
        this.editor = editor;
        perf = editor.perfService == null ? new PerfService() : editor.perfService;
        diagnosticLog = new DiagnosticLog(editor.errorReporter.getLogPath());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, WorkbenchStyle.px(10)));
        int inset = WorkbenchStyle.px(12);
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(surface);

        var header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(4)));
        var title = new JLabel("Performance Diagnostics");
        title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD, title.getFont().getSize2D() + WorkbenchStyle.px(6)));
        header.add(title, BorderLayout.NORTH);
        var scope = new JLabel("Timings and diagnostic records stay on this device.");
        scope.putClientProperty("shed.muted", true);
        header.add(scope, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        timings.setName("diagnostics.timings");
        entries.setName("diagnostics.entries");
        AccessibilitySupport.describe(timings, "Recorded timings", "Timing measurements in microseconds. Select a row for its latest details.");
        AccessibilitySupport.describe(entries, "Diagnostic log entries", "Recent local errors. Select a row for the cause and remediation.");
        timings.getSelectionModel().addListSelectionListener(event -> {
            int row = timings.getSelectedRow();
            showText(timingDetails, row < 0 ? "" : metrics.get(row).detail());
        });
        entries.getSelectionModel().addListSelectionListener(event -> showEntry());
        tabs.addTab("Timings", view(timingStatus, timings, timingDetails));
        tabs.addTab("Slow Edits", new JScrollPane(slowEdits));
        tabs.addTab("Diagnostic Log", view(logStatus, entries, logDetails));
        tabs.addChangeListener(event -> updateActions());
        tabs.setSelectedIndex(showLog ? 2 : 0);
        add(tabs, BorderLayout.CENTER);
        add(footer(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 850, 550);
        pack();
        setLocationRelativeTo(editor);
    }

    private JPanel view(JLabel status, JTable table, JTextArea details) {
        var panel = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        status.setBorder(BorderFactory.createEmptyBorder(WorkbenchStyle.px(8), WorkbenchStyle.px(2), 0, 0));
        panel.add(status, BorderLayout.NORTH);
        var main = new JScrollPane(table);
        main.setBorder(BorderFactory.createEmptyBorder());
        var description = new JScrollPane(details);
        description.setBorder(BorderFactory.createEmptyBorder());
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, main, description);
        split.setResizeWeight(0.72);
        panel.add(split);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(0.72));
        return panel;
    }

    private JPanel footer() {
        var panel = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(6), 0));
        var refresh = FlatWorkbenchControls.button("Refresh", WorkbenchIcons.REFRESH);
        refresh.addActionListener(event -> refresh());
        copy.addActionListener(event -> {
            if (log == null) return;
            String report = tabs.getSelectedIndex() == 2 ? LocalPerformanceDiagnostics.diagnostics(log)
                : LocalPerformanceDiagnostics.overview(log, perf, editor.sessionConfigController.canBenchmarkWorkspaceIndex());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(report), null);
            copy.setText("Copied");
        });
        benchmark.addActionListener(event -> editor.showMessage(editor.showPerfReport("benchmark")));
        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        panel.add(refresh);
        panel.add(copy);
        panel.add(benchmark);
        panel.add(close);
        getRootPane().setDefaultButton(close);
        updateActions();
        return panel;
    }

    private void refresh() {
        timings.clearSelection();
        showText(timingDetails, "");
        metrics = perf.timings();
        timingRows.set(metrics.stream().map(row -> new Object[] {row.name(), row.count(), row.last(), row.average(), row.p95(), row.maximum()}).toList());
        timingStatus.setText(metrics.isEmpty() ? "No timings recorded yet."
            : "%,d samples across %d metrics · durations in µs".formatted(metrics.stream().mapToLong(PerfService.Timing::count).sum(), metrics.size()));
        if (!metrics.isEmpty()) timings.setRowSelectionInterval(0, 0);
        String edits = perf.slowEditDetails();
        showText(slowEdits, edits.equals("none\n") ? "No edits of 16 ms or longer recorded." : edits);
        copy.setText("Copy details");
        logStatus.setText("Reading local log…");
        long request = ++generation;
        if (logJob >= 0) editor.asyncJobService.cancel(logJob);
        logJob = editor.asyncJobService.submit("Read local diagnostic log", token -> diagnosticLog.inspect(20), (job, snapshot, error) -> {
            if (request != generation || !isDisplayable()) return;
            logJob = -1;
            entries.clearSelection();
            log = snapshot;
            var rows = log == null ? List.<DiagnosticLog.Entry>of() : log.latestEntries();
            logRows.set(rows.stream().map(entry -> new Object[] {entry.timestamp(), entry.severity(), entry.subsystem(), entry.context()}).toList());
            String summary = log == null ? "Unable to read the diagnostic log" : switch (log.status()) {
                case MISSING -> "No local diagnostic log yet";
                case UNREADABLE -> "Unable to read the diagnostic log";
                case AVAILABLE -> "%,d entries · latest %d shown".formatted(log.entries(), rows.size())
                    + (log.malformedEntries() == 0 ? "" : " · " + log.malformedEntries() + " unreadable");
            };
            logStatus.setText(summary);
            logStatus.setToolTipText(diagnosticLog.getPath().toString());
            if (rows.isEmpty()) showText(logDetails, diagnosticLog.getPath().toString());
            else entries.setRowSelectionInterval(0, 0);
            updateActions();
        });
        updateActions();
    }

    private void showEntry() {
        int selected = entries.getSelectedRow();
        if (log == null || selected < 0) {
            showText(logDetails, "");
            return;
        }
        var row = log.latestEntries().get(selected);
        showText(logDetails, row.context() + "\n\nCause: " + row.causeType()
            + (row.causeMessage().isBlank() ? "" : "\n" + row.causeMessage())
            + (row.remediation().isBlank() ? "" : "\n\nRemediation: " + row.remediation()));
    }

    private void updateActions() {
        benchmark.setVisible(tabs.getSelectedIndex() == 0 && editor.sessionConfigController.canBenchmarkWorkspaceIndex());
        copy.setEnabled(log != null);
        copy.setText("Copy details");
    }

    @Override public void dispose() {
        generation++;
        if (logJob >= 0) editor.asyncJobService.cancel(logJob);
        super.dispose();
    }

    private static JTextArea details(int rows) {
        var text = new JTextArea(rows, 1);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        int pad = WorkbenchStyle.px(8);
        text.setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        return text;
    }

    private static void showText(JTextArea text, String value) {
        text.setText(value);
        text.setCaretPosition(0);
    }

    private static JTable table(Rows model, int... widths) {
        var table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var renderer = new javax.swing.table.DefaultTableCellRenderer() {
            @Override public java.awt.Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                    boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                int inset = WorkbenchStyle.px(8);
                setBorder(BorderFactory.createEmptyBorder(0, inset, 0, inset));
                setHorizontalAlignment(value instanceof Number ? TRAILING : LEADING);
                return this;
            }
        };
        renderer.putClientProperty("html.disable", true);
        table.setDefaultRenderer(Object.class, renderer);
        table.getTableHeader().setReorderingAllowed(false);
        for (int column = 0; column < widths.length; column++)
            table.getColumnModel().getColumn(column).setPreferredWidth(WorkbenchStyle.px(widths[column]));
        return table;
    }

    private static final class Rows extends AbstractTableModel {
        private final String[] columns;
        private List<Object[]> values = List.of();
        Rows(String... columns) { this.columns = columns; }
        void set(List<Object[]> rows) { values = rows; fireTableDataChanged(); }
        @Override public int getRowCount() { return values.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Object getValueAt(int row, int column) { return values.get(row)[column]; }
    }
}
