package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.table.TableCellRenderer;

final class WorkbenchTablePopup extends JDialog {
    private final Texteditor editor;
    private final WorkbenchTablePanel table;
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
    private int selection = -1;

    WorkbenchTablePopup(Texteditor editor, String title, String context, String empty, List<String[]> rows,
                        String[] columns, int... widths) {
        super(editor, title, true);
        this.editor = editor;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        int gap = WorkbenchStyle.px(10);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, gap));
        surface.setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        setContentPane(surface);
        table = new WorkbenchTablePanel(title, context, empty, rows, columns, widths);
        table.setHeading(title);
        surface.add(table, BorderLayout.CENTER);
        surface.add(actions, BorderLayout.SOUTH);
    }

    void setInitialFilter(String value) { table.setInitialFilter(value); }
    void sortNumerically(int column) { table.sortNumerically(column); }
    void renderColumn(int column, TableCellRenderer renderer) { table.renderColumn(column, renderer); }
    void enableLiveSearch(String placeholder, String initial, Consumer<String> search) {
        table.enableLiveSearch(placeholder, initial, search);
    }
    void showSearchResults(List<String[]> rows, String status, String empty) { table.showSearchResults(rows, status, empty); }
    void preview(String title, IntFunction<String> contents) { table.preview(title, contents); }
    void sourcePreview(String title, IntFunction<String> contents) { table.preview(title, contents, editor.resolveEditorFont()); }

    int showPopup(String actionLabel) {
        return showPopup(actionLabel, row -> true);
    }

    int showPopup(String actionLabel, IntPredicate canOpen) {
        addCloseButton("Close");
        if (actionLabel != null && table.hasResults()) {
            var open = FlatWorkbenchControls.button(actionLabel);
            table.onSelection(open, canOpen, row -> {
                selection = row;
                dispose();
            });
            actions.add(open);
            getRootPane().setDefaultButton(open);
        }
        open();
        return selection;
    }

    void showReview(String applyLabel, Runnable apply) {
        setModal(false);
        getRootPane().setDefaultButton(addCloseButton(apply == null ? "Close" : "Cancel"));
        if (apply != null) {
            var button = FlatWorkbenchControls.button(applyLabel);
            button.addActionListener(event -> apply.run());
            actions.add(button);
        }
        open();
    }

    private JButton addCloseButton(String label) {
        var button = FlatWorkbenchControls.button(label);
        button.addActionListener(event -> dispose());
        actions.add(button);
        return button;
    }

    private void open() {
        editor.editorUiController.prepareDialog(this, 790, table.popupHeight());
        pack();
        setLocationRelativeTo(editor);
        setVisible(true);
    }

    @Override public void dispose() {
        table.releaseSearch();
        super.dispose();
    }
}
