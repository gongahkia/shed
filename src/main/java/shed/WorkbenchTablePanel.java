package shed;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;

final class WorkbenchTablePanel extends JPanel {
    private static final class Rows extends AbstractTableModel {
        private final String[] columns;
        private List<String[]> entries;

        Rows(String[] columns, List<String[]> entries) {
            this.columns = columns.clone();
            this.entries = List.copyOf(entries);
        }

        void replace(List<String[]> values) {
            entries = List.copyOf(values);
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return entries.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Object getValueAt(int row, int column) { return entries.get(row)[column]; }
    }

    private final JTable table;
    private final Rows model;
    private final TableRowSorter<Rows> sorter;
    private final JPanel results = new JPanel(new BorderLayout());
    private final JPanel header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
    private final JLabel contextLabel = new JLabel();
    private JTextField filter;
    private DocumentListener filterChanges;
    private ActionListener filterAccept;
    private Consumer<String> liveSearch;
    private JButton selectionButton;
    private boolean hasPreview;
    private String emptyText;

    WorkbenchTablePanel(String title, String context, String empty, List<String[]> rows,
                        String[] columns, int... widths) {
        super(new BorderLayout(0, WorkbenchStyle.px(10)));
        emptyText = empty;
        model = new Rows(columns, rows);
        table = new JTable(model);
        table.setDefaultRenderer(Object.class, WorkbenchStyle.plainCellRenderer());
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName(title);
        for (int index = 0; index < widths.length; index++) {
            table.getColumnModel().getColumn(index).setPreferredWidth(WorkbenchStyle.px(widths[index]));
        }
        WorkbenchStyle.emptyText(table, empty);
        sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        results.add(new JScrollPane(table));
        add(results, BorderLayout.CENTER);

        contextLabel.putClientProperty("html.disable", true);
        WorkbenchStyle.intent(contextLabel, "muted");
        header.add(contextLabel, BorderLayout.CENTER);
        setContext(context);
        if (!rows.isEmpty()) installFilter("Filter " + title.toLowerCase(java.util.Locale.ROOT));
        add(header, BorderLayout.NORTH);
        if (!rows.isEmpty()) table.setRowSelectionInterval(0, 0);
    }

    void setHeading(String title) {
        var heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 4f));
        header.add(heading, BorderLayout.NORTH);
    }

    void setInitialFilter(String value) {
        if (filter != null && value != null) filter.setText(value);
    }

    void sortNumerically(int column) {
        sorter.setComparator(column, Comparator.<String>comparingInt(Integer::parseInt));
    }

    void renderColumn(int column, TableCellRenderer renderer) {
        table.getColumnModel().getColumn(column).setCellRenderer(renderer);
    }

    void enableLiveSearch(String placeholder, String initial, Consumer<String> search) {
        liveSearch = search;
        installFilter(placeholder);
        setInitialFilter(initial);
    }

    void showSearchResults(List<String[]> rows, String status, String empty) {
        table.clearSelection();
        emptyText = empty;
        model.replace(rows);
        setContext(status);
        WorkbenchStyle.emptyText(table, empty);
        selectFirstMatch();
    }

    private void setContext(String context) {
        contextLabel.setText(context);
        contextLabel.setToolTipText(context);
        contextLabel.setVisible(!context.isBlank());
    }

    private void installFilter(String placeholder) {
        filter = FlatWorkbenchControls.search(placeholder);
        filter.getAccessibleContext().setAccessibleName(placeholder);
        header.add(filter, BorderLayout.SOUTH);
        filterChanges = new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { update(); }
            @Override public void removeUpdate(DocumentEvent event) { update(); }
            @Override public void changedUpdate(DocumentEvent event) { update(); }

            private void update() {
                String text = filter.getText().strip();
                if (liveSearch != null) {
                    liveSearch.accept(text);
                    return;
                }
                sorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(text)));
                WorkbenchStyle.emptyText(table, text.isEmpty() ? emptyText : "No results match the filter");
                selectFirstMatch();
            }
        };
        filter.getDocument().addDocumentListener(filterChanges);
        filterAccept = event -> {
            if (selectionButton != null && selectionButton.isEnabled()) selectionButton.doClick();
        };
        filter.addActionListener(filterAccept);
        filter.registerKeyboardAction(event -> moveSelection(-1), KeyStroke.getKeyStroke("UP"), JTextField.WHEN_FOCUSED);
        filter.registerKeyboardAction(event -> moveSelection(1), KeyStroke.getKeyStroke("DOWN"), JTextField.WHEN_FOCUSED);
    }

    private void selectFirstMatch() {
        if (table.getRowCount() > 0 && table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
    }

    private void moveSelection(int delta) {
        if (table.getRowCount() == 0) return;
        int row = Math.max(0, Math.min(table.getRowCount() - 1, table.getSelectedRow() + delta));
        table.setRowSelectionInterval(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    void preview(String title, IntFunction<String> contents) {
        preview(title, contents, null);
    }

    /** With a source font, the preview keeps indentation and gutter alignment instead of wrapping prose. */
    void preview(String title, IntFunction<String> contents, Font sourceFont) {
        hasPreview = true;
        var text = new JTextArea();
        text.setEditable(false);
        text.getAccessibleContext().setAccessibleName(title);
        if (sourceFont == null) {
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
        } else {
            text.setFont(sourceFont.deriveFont(table.getFont().getSize2D()));
        }
        var heading = new JLabel(title);
        heading.setLabelFor(text);
        var detail = new JPanel(new BorderLayout(0, WorkbenchStyle.px(5)));
        detail.add(heading, BorderLayout.NORTH);
        detail.add(new JScrollPane(text), BorderLayout.CENTER);
        var scroll = results.getComponent(0);
        results.remove(scroll);
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll, detail);
        split.setResizeWeight(0.64);
        results.add(split);
        Runnable update = () -> {
            int selected = selectedRow();
            text.setText(selected < 0 ? "" : contents.apply(selected));
            text.setCaretPosition(0);
        };
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) update.run();
        });
        update.run();
    }

    void enableFiltering(String placeholder) {
        if (filter == null) installFilter(placeholder);
    }

    String filterText() { return filter == null ? "" : filter.getText(); }

    void focusFilter() {
        if (filter != null) filter.requestFocusInWindow();
        else table.requestFocusInWindow();
    }

    void onSelection(JButton button, IntPredicate canOpen, java.util.function.IntConsumer action) {
        Runnable updateAction = () -> {
            int row = selectedRow();
            button.setEnabled(row >= 0 && canOpen.test(row));
        };
        updateAction.run();
        button.addActionListener(event -> {
            int row = selectedRow();
            if (row >= 0 && canOpen.test(row)) action.accept(row);
        });
        table.getSelectionModel().addListSelectionListener(event -> updateAction.run());
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && event.getButton() == MouseEvent.BUTTON1
                    && table.rowAtPoint(event.getPoint()) >= 0) button.doClick();
            }
        });
        table.registerKeyboardAction(event -> button.doClick(), KeyStroke.getKeyStroke("ENTER"), JTable.WHEN_FOCUSED);
        selectionButton = button;
    }

    boolean hasResults() { return model.getRowCount() > 0 || liveSearch != null; }
    int popupHeight() { return hasPreview ? 560 : hasResults() ? 440 : 220; }

    private int selectedRow() {
        int selected = table.getSelectedRow();
        return selected < 0 ? -1 : table.convertRowIndexToModel(selected);
    }

    void releaseSearch() {
        if (filter != null) {
            filter.removeActionListener(filterAccept);
            filter.getDocument().removeDocumentListener(filterChanges);
            filter = null;
        }
        liveSearch = null;
    }
}
