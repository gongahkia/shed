package shed;

import java.awt.Component;
import java.io.File;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;

/** Shared, searchable picker for Find References and multiple Go to Implementation results. */
final class LspLocationPicker {
    record Row(LspClient.Location location, String path, String file, LspLocationRequests.Preview preview) {
        int line() { return location.getLine() + 1; }
        int column() { return location.getCharacter() + 1; }
    }

    static final Comparator<Row> ORDER = Comparator.comparing(Row::path).thenComparingInt(Row::line).thenComparingInt(Row::column);

    private LspLocationPicker() { }

    /** Workspace-relative path when the target is inside the workspace, otherwise the absolute path. */
    static String displayPath(String path, Path workspace) {
        if (workspace != null) {
            try {
                Path target = Path.of(path).toAbsolutePath().normalize();
                Path root = workspace.toAbsolutePath().normalize();
                if (target.startsWith(root) && !target.equals(root)) return root.relativize(target).toString();
            } catch (RuntimeException ignored) {
                // Fall through to the absolute path for unusual file-system paths.
            }
        }
        return path;
    }

    static String summary(LspLocationRequests.Kind kind, String symbol, List<Row> rows) {
        int files = new HashSet<>(rows.stream().map(Row::path).toList()).size();
        String noun = rows.size() == 1 ? kind.singular : kind.plural;
        String subject = symbol == null || symbol.isBlank() ? "" : (kind == LspLocationRequests.Kind.REFERENCES ? " to " : " of ") + symbol;
        return rows.size() + " " + noun + subject + " in " + files + (files == 1 ? " file" : " files");
    }

    static List<String[]> tableRows(List<Row> rows) {
        return rows.stream().map(row -> new String[] {
            row.file(), Integer.toString(row.line()), Integer.toString(row.column()), row.preview().line()
        }).toList();
    }

    /** Shows the modal picker and returns the selected row, or -1 when it was dismissed. */
    static int pick(Texteditor editor, LspLocationRequests.Kind kind, String symbol, List<Row> rows) {
        var popup = new WorkbenchTablePopup(editor, kind.title, summary(kind, symbol, rows), kind.empty(), tableRows(rows),
            new String[] {"File", "Line", "Column", "Source"}, 196, 52, 92, 430);
        popup.sortNumerically(1);
        popup.sortNumerically(2);
        popup.renderColumn(0, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                     boolean focused, int row, int column) {
                putClientProperty("html.disable", true);
                super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                setToolTipText(rows.get(table.convertRowIndexToModel(row)).path());
                return this;
            }
        });
        popup.sourcePreview("Source", row -> {
            String context = rows.get(row).preview().context();
            return context.isBlank() ? "No preview is available for " + new File(rows.get(row).path()).getName() + "." : context;
        });
        return popup.showPopup("Open Location");
    }
}
