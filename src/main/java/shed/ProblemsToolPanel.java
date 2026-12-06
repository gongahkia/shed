package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

final class ProblemsToolPanel implements ToolWindowHost.ToolSurface {
    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private static final List<String> COLUMNS = List.of("Severity", "Source", "File", "Location", "Message");
    private final JTextField filter = FlatWorkbenchControls.search("Filter problems");
    private final JComboBox<String> severity = new JComboBox<>(new String[] {"All", "Errors", "Warnings", "Info", "Hints", "Other"});
    private List<ProblemsService.Problem> visible = List.of();
    private final AbstractTableModel rows = new AbstractTableModel() {
        @Override public int getRowCount() { return visible.size(); }
        @Override public int getColumnCount() { return COLUMNS.size(); }
        @Override public String getColumnName(int column) { return COLUMNS.get(column); }
        @Override public Object getValueAt(int row, int column) {
            var problem = visible.get(row);
            return switch (column) {
                case 0 -> severityLabel(problem.severity());
                case 1 -> problem.source();
                case 2 -> displayPath(problem.filePath());
                case 3 -> problem.line() + ":" + problem.column();
                case 4 -> problem.message();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    };
    private final JTable table = new JTable(rows);
    private final JLabel state = new JLabel();
    private final JButton open = FlatWorkbenchControls.button("Open Source");

    ProblemsToolPanel(Texteditor editor) {
        this.editor = editor;
        panel.setName("problems");
        filter.setName("problems.filter");
        table.setName("problems.results");
        state.putClientProperty("shed.muted", true);
        panel.add(toolbar(), BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout(6, 0));
        footer.add(state, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.add(open);
        footer.add(actions, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);
        AccessibilitySupport.describe(filter, "Filter problems", "Filter diagnostics by source, path or message.");
        AccessibilitySupport.describe(severity, "Severity", "Show all problems or only problems with this severity.");
        AccessibilitySupport.describe(table, "Problems", "Select a diagnostic, then press Enter to open its source location.");
        open.setEnabled(false);
        open.addActionListener(event -> openSelected());
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(event -> open.setEnabled(table.getSelectedRow() >= 0));
        table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openProblem");
        table.getActionMap().put("openProblem", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { openSelected(); }
        });
        filter.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "results");
        filter.getActionMap().put("results", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                if (table.getRowCount() == 0) return;
                if (table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
                table.requestFocusInWindow();
            }
        });
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable source, Object value, boolean selected, boolean focused, int row, int column) {
                putClientProperty("html.disable", true);
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                int modelColumn = table.convertColumnIndexToModel(column);
                var problem = visible.get(table.convertRowIndexToModel(row));
                setHorizontalAlignment(modelColumn == 3 ? TRAILING : LEADING);
                String tooltip = modelColumn == 2 ? problem.filePath() : String.valueOf(value);
                setToolTipText(tooltip.isBlank() ? null : COLUMNS.get(modelColumn) + ": " + tooltip);
                if (!selected) {
                    var color = modelColumn == 0 ? switch (problem.severity()) {
                        case ERROR -> UIManager.getColor("shed.error");
                        case WARNING -> UIManager.getColor("shed.warning");
                        default -> editor.configManager.getMutedForegroundColor();
                    } : modelColumn == 1 || modelColumn == 3 ? editor.configManager.getMutedForegroundColor() : source.getForeground();
                    setForeground(AccessibilitySupport.readableText(color, getBackground()));
                }
                return this;
            }
        });
        table.setAutoCreateRowSorter(true);
        table.setShowGrid(false);
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && event.getButton() == MouseEvent.BUTTON1 && table.rowAtPoint(event.getPoint()) >= 0) {
                    openSelected();
                }
            }
        });
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refresh(); }
            @Override public void removeUpdate(DocumentEvent event) { refresh(); }
            @Override public void changedUpdate(DocumentEvent event) { refresh(); }
        });
        severity.addActionListener(event -> refresh());
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { filter.requestFocusInWindow(); }

    @Override public void refreshAppearance() {
        double zoom = editor.configManager.getUiZoom();
        int padding = UiZoom.scale(10, zoom);
        panel.setBorder(BorderFactory.createEmptyBorder(padding, padding, padding, padding));
        var metrics = table.getFontMetrics(table.getFont());
        table.setRowHeight(Math.max(UiZoom.scale(32, zoom), metrics.getHeight() + UiZoom.scale(10, zoom)));
        int[] widths = {86, 98, 165, 74, 480};
        for (int index = 0; index < widths.length; index++) {
            var column = table.getColumnModel().getColumn(table.convertColumnIndexToView(index));
            column.setPreferredWidth(UiZoom.scale(widths[index], zoom));
        }
    }

    @Override public void refresh() {
        List<ProblemsService.Problem> all = editor.problemsController.snapshot();
        String query = filter.getText() == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
        String selectedSeverity = String.valueOf(severity.getSelectedItem()).toLowerCase(Locale.ROOT);
        int selectedRow = table.getSelectedRow();
        String selectedIdentity = selectedRow < 0 || table.convertRowIndexToModel(selectedRow) >= visible.size()
            ? null : visible.get(table.convertRowIndexToModel(selectedRow)).identity();
        var matching = new ArrayList<ProblemsService.Problem>();
        int errors = 0;
        int warnings = 0;
        for (ProblemsService.Problem problem : all) {
            if (!matchesSeverity(problem, selectedSeverity) || !matchesQuery(problem, query)) continue;
            matching.add(problem);
            if (problem.severity() == ProblemsService.Severity.ERROR) errors++;
            if (problem.severity() == ProblemsService.Severity.WARNING) warnings++;
        }
        visible = matching;
        rows.fireTableDataChanged();
        for (int row = 0; row < visible.size(); row++) if (visible.get(row).identity().equals(selectedIdentity)) {
            int view = table.convertRowIndexToView(row); if (view >= 0) table.setRowSelectionInterval(view, view); break;
        }
        WorkbenchStyle.emptyText(table, all.isEmpty() ? "No problems reported in this workspace" : "No problems match the current filters");
        String total = visible.size() == all.size() ? count(all.size(), "problem") : visible.size() + " of " + count(all.size(), "problem");
        if (errors > 0) total += " · " + count(errors, "error");
        if (warnings > 0) total += " · " + count(warnings, "warning");
        state.setText(total);
    }

    void selectFilter(String value) {
        String normalized = value == null ? "all" : value.trim().toLowerCase(Locale.ROOT);
        String target = switch (normalized) {
            case "errors" -> "Errors";
            case "warnings" -> "Warnings";
            case "info" -> "Info";
            case "hints" -> "Hints";
            case "other" -> "Other";
            default -> "All";
        };
        severity.setSelectedItem(target);
    }

    private JPanel toolbar() {
        JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.add(filter, BorderLayout.CENTER);
        toolbar.add(severity, BorderLayout.EAST);
        return toolbar;
    }

    private void openSelected() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) { editor.showMessage("Select a problem"); return; }
        int modelRow = table.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= visible.size()) { editor.showMessage("Problem selection changed; refresh and retry"); return; }
        var problem = visible.get(modelRow);
        editor.toolWindowHost.dismissPopup(ToolWindowHost.Tab.PROBLEMS);
        editor.showMessage(editor.problemsController.open(problem));
    }

    private static String count(int quantity, String kind) { return quantity + " " + kind + (quantity == 1 ? "" : "s"); }

    private static String severityLabel(ProblemsService.Severity severity) {
        return switch (severity) {
            case ERROR -> "Error";
            case WARNING -> "Warning";
            case INFO -> "Info";
            case HINT -> "Hint";
            case OTHER -> "Other";
        };
    }

    private static boolean matchesSeverity(ProblemsService.Problem problem, String selected) {
        return "all".equals(selected) || problem.severity().name().toLowerCase(Locale.ROOT).equals(selected.substring(0, selected.length() - (selected.endsWith("s") ? 1 : 0)));
    }

    private static boolean matchesQuery(ProblemsService.Problem problem, String query) {
        if (query.isEmpty()) return true;
        String haystack = (problem.source() + " " + problem.filePath() + " " + problem.line() + " " + problem.message()).toLowerCase(Locale.ROOT);
        return haystack.contains(query);
    }

    private static String displayPath(String path) {
        if (path == null || path.isBlank()) return "";
        String name = new File(path).getName();
        return name.isBlank() ? path : name;
    }

}
