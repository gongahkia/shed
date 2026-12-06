package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Navigates the existing quickfix service without creating a source document. */
final class QuickfixToolPanel implements ToolWindowHost.ToolSurface {
    private static final int DISPLAY_LIMIT = 10_000;
    private static final List<String> COLUMNS = List.of("File", "Location", "Message");

    private record Result(int index, QuickfixService.Entry entry) { }

    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(8, 8));
    private final JTextField filter = FlatWorkbenchControls.search("Filter results");
    private final JLabel state = new JLabel();
    private final JButton open = FlatWorkbenchControls.button("Open Source");
    private List<Result> visible = List.of();
    private final AbstractTableModel rows = new AbstractTableModel() {
        @Override public int getRowCount() { return visible.size(); }
        @Override public int getColumnCount() { return COLUMNS.size(); }
        @Override public String getColumnName(int column) { return COLUMNS.get(column); }
        @Override public Object getValueAt(int row, int column) {
            var entry = visible.get(row).entry();
            return switch (column) {
                case 0 -> new File(entry.getFilePath()).getName();
                case 1 -> location(entry);
                case 2 -> entry.getMessage();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    };
    private final JTable table = new JTable(rows);

    QuickfixToolPanel(Texteditor editor) {
        this.editor = editor;
        panel.setName("quickfix");
        filter.setName("quickfix.filter");
        table.setName("quickfix.results");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setShowGrid(false);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable owner, Object value, boolean selected,
                    boolean focused, int row, int column) {
                putClientProperty("html.disable", true);
                super.getTableCellRendererComponent(owner, value, selected, focused, row, column);
                int model = owner.convertColumnIndexToModel(column);
                var entry = visible.get(owner.convertRowIndexToModel(row)).entry();
                setHorizontalAlignment(model == 1 ? TRAILING : LEADING);
                String tooltip = model == 0 ? entry.getFilePath() : String.valueOf(value);
                setToolTipText(tooltip.isBlank() ? null : COLUMNS.get(model) + ": " + tooltip);
                if (model == 1 && !selected) {
                    setForeground(AccessibilitySupport.readableText(editor.configManager.getMutedForegroundColor(), getBackground()));
                }
                return this;
            }
        });
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.add(open);
        var footer = new JPanel(new BorderLayout(8, 0));
        footer.add(state, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        panel.add(filter, BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);

        open.setEnabled(false);
        open.addActionListener(event -> openSelected());
        filter.addActionListener(event -> openSelected());
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refresh(); }
            @Override public void removeUpdate(DocumentEvent event) { refresh(); }
            @Override public void changedUpdate(DocumentEvent event) { refresh(); }
        });
        filter.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "results");
        filter.getActionMap().put("results", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (table.getRowCount() > 0) table.requestFocusInWindow();
            }
        });
        table.getSelectionModel().addListSelectionListener(event -> open.setEnabled(table.getSelectedRow() >= 0));
        table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open");
        table.getActionMap().put("open", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { openSelected(); }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && table.rowAtPoint(event.getPoint()) >= 0) {
                    openSelected();
                }
            }
        });
        AccessibilitySupport.describe(filter, "Filter results", "Filter by path, location or message. Down focuses results. Enter opens the selected result.");
        AccessibilitySupport.describe(table, "Navigation results", "Select a result and press Enter to open its source location.");
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { filter.requestFocusInWindow(); }

    @Override public void refreshAppearance() {
        double zoom = editor.configManager.getUiZoom();
        int padding = UiZoom.scale(10, zoom);
        panel.setBorder(BorderFactory.createEmptyBorder(padding, padding, padding, padding));
        int height = table.getFontMetrics(table.getFont()).getHeight();
        table.setRowHeight(Math.max(UiZoom.scale(32, zoom), height + padding));
        int[] widths = {180, 80, 500};
        for (int column = 0; column < widths.length; column++) {
            table.getColumnModel().getColumn(table.convertColumnIndexToView(column)).setPreferredWidth(UiZoom.scale(widths[column], zoom));
        }
    }

    @Override public void refresh() {
        var quickfix = editor.quickfixService;
        var entries = quickfix.entries();
        int count = Math.min(entries.size(), DISPLAY_LIMIT);
        String query = filter.getText().trim().toLowerCase(Locale.ROOT);
        Result previous = selectedResult();
        var matching = new ArrayList<Result>();
        int selected = -1;
        int current = -1;
        for (int index = 0; index < count; index++) {
            var entry = entries.get(index);
            if (!query.isEmpty() && !matches(entry, query)) continue;
            if (previous != null && previous.entry() == entry && previous.index() == index) selected = matching.size();
            if (quickfix.currentIndex() == index) current = matching.size();
            matching.add(new Result(index, entry));
        }
        visible = matching;
        rows.fireTableDataChanged();
        if (!visible.isEmpty()) {
            int selection = selected >= 0 ? selected : Math.max(0, current);
            table.setRowSelectionInterval(selection, selection);
        }
        WorkbenchStyle.emptyText(table, entries.isEmpty() ? "No navigation results yet" : "No results match the filter");
        String shown = visible.size() == entries.size() ? Integer.toString(visible.size()) : visible.size() + " of " + entries.size();
        state.setText(quickfix.getTitle() + " · " + shown + (entries.size() == 1 ? " result" : " results")
            + (count < entries.size() ? " · first 10,000 available to filter" : ""));
    }

    private Result selectedResult() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= table.getRowCount()) return null;
        int index = table.convertRowIndexToModel(row);
        return index < visible.size() ? visible.get(index) : null;
    }

    private void openSelected() {
        Result selected = selectedResult();
        if (selected == null) return;
        var current = editor.quickfixService.entries();
        if (selected.index() >= current.size() || current.get(selected.index()) != selected.entry()) {
            refresh();
            editor.showMessage("Results changed; select the location again.");
            return;
        }
        editor.toolWindowHost.dismissPopup(ToolWindowHost.Tab.QUICKFIX);
        editor.showMessage(editor.quickfixCurrent(Integer.toString(selected.index() + 1)));
    }

    private static String location(QuickfixService.Entry entry) { return entry.getLine() + ":" + entry.getColumn(); }

    private static boolean matches(QuickfixService.Entry entry, String query) {
        return (entry.getFilePath() + " " + location(entry) + " " + entry.getMessage()).toLowerCase(Locale.ROOT).contains(query);
    }
}
