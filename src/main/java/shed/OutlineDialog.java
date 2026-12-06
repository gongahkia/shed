package shed;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;

/** Presentation of the existing revision-validated symbol cache. */
final class OutlineDialog extends JDialog {
    private static final int SYMBOL_LIMIT = 2_000;
    private static final String LIST_DESCRIPTION = "Classes, functions and headings. Enter expands a group or reveals a declaration.";

    private record GroupKey(SymbolService.Symbol parent, String name, String kind, int level) { }

    private record Group(List<SymbolService.Symbol> declarations) {
        SymbolService.Symbol first() { return declarations.getFirst(); }
        boolean repeated() { return declarations.size() > 1; }
        String name() { return first().getName(); }
    }

    private record Row(Group group, SymbolService.Symbol declaration) {
        boolean header() { return declaration == null; }

        @Override public String toString() {
            return header() ? group.name() + " (" + group.declarations().size() + " declarations)"
                : declaration.getName() + " · Line " + declaration.getLine();
        }
    }

    private final Texteditor editor;
    private final DefaultListModel<Row> model = new DefaultListModel<>();
    private final JList<Row> list;
    private final RowGroupMotion groupMotion;
    private final JLabel file = new JLabel();
    private final JLabel state = new JLabel();
    private final JTextField filter = FlatWorkbenchControls.search("Filter symbols");
    private final JPanel content;
    private FileBuffer buffer;
    private VersionedTextSnapshot text;
    private List<SymbolService.Symbol> symbols = List.of();
    private List<Group> groups = List.of();
    private final Set<SymbolService.Symbol> expanded = new HashSet<>();
    private List<Row> destinations = List.of();

    OutlineDialog(Texteditor editor) {
        super(editor, "Outline", false);
        this.editor = editor;
        list = new JList<>(model) {
            @Override protected void paintComponent(Graphics graphics) {
                if (!groupMotion.paint(graphics, super::paintComponent)) super.paintComponent(graphics);
            }

            @Override protected void processMouseEvent(MouseEvent event) {
                MouseEvent adjusted = groupMotion.mouseEvent(event);
                if (adjusted != null) super.processMouseEvent(adjusted);
                if (adjusted == null || adjusted.isConsumed()) event.consume();
            }

            @Override public String getToolTipText(MouseEvent event) {
                int y = groupMotion.modelY(event.getY());
                if (y < 0) return null;
                var point = new Point(event.getX(), y);
                int row = locationToIndex(point);
                return row >= 0 && getCellBounds(row, row).contains(point) ? describeRow(model.get(row)) : null;
            }
        };
        groupMotion = new RowGroupMotion(list, editor.getRootPane());
        setName("workbench.outline");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        content = PopupMotion.panel(editor.getRootPane(), new BorderLayout());
        setContentPane(content);

        var close = FlatWorkbenchControls.button(null, WorkbenchIcons.CLOSE);
        close.setName("outline.close");
        close.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        close.setToolTipText("Close Outline");
        AccessibilitySupport.describe(close, "Close Outline", "Dismiss the symbol popup.");
        close.addActionListener(event -> dispose());

        var title = new JLabel("Outline");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        var heading = new JPanel(new BorderLayout());
        heading.add(title, BorderLayout.CENTER);
        heading.add(close, BorderLayout.EAST);
        file.setName("outline.file");
        file.putClientProperty("shed.muted", true);
        file.putClientProperty("html.disable", true);
        file.setVisible(false);
        var context = new JPanel(new BorderLayout());
        context.add(heading, BorderLayout.NORTH);
        context.add(file, BorderLayout.SOUTH);
        var controls = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        controls.add(context, BorderLayout.NORTH);
        controls.add(filter, BorderLayout.CENTER);
        add(controls, BorderLayout.NORTH);

        list.setName("outline.symbols");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setToolTipText("");
        list.setCellRenderer(new SymbolRow());
        list.addPropertyChangeListener("font", event -> refreshDensity());
        AccessibilitySupport.describe(list, "Document outline", LIST_DESCRIPTION);
        add(new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER),
            BorderLayout.CENTER);

        state.setName("outline.status");
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        bindNavigation("outline.previous", KeyEvent.VK_UP, -1);
        bindNavigation("outline.next", KeyEvent.VK_DOWN, 1);
        add(state, BorderLayout.SOUTH);

        filter.setName("outline.filter");
        AccessibilitySupport.describe(filter, "Filter symbols", "Type a symbol name. Press Down to browse matches or Enter to open the selection.");
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterSymbols(); }
            @Override public void removeUpdate(DocumentEvent event) { filterSymbols(); }
            @Override public void changedUpdate(DocumentEvent event) { filterSymbols(); }
        });
        filter.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "browseSymbols");
        filter.getActionMap().put("browseSymbols", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (model.isEmpty()) return;
                selectFirstIfNeeded();
                list.requestFocusInWindow();
            }
        });
        filter.addActionListener(event -> {
            selectFirstIfNeeded();
            reveal();
            if (list.getSelectedValue() != null && list.getSelectedValue().header()) list.requestFocusInWindow();
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "reveal");
        list.getActionMap().put("reveal", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { reveal(); }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                int index = list.locationToIndex(event.getPoint());
                if (index < 0) return;
                var bounds = list.getCellBounds(index, index);
                if (!bounds.contains(event.getPoint())) return;
                Row row = model.get(index);
                boolean disclosure = row.header() && event.getX() - bounds.x
                    < rowIndent(row) + WorkbenchIcons.NEXT.getIconWidth() + WorkbenchStyle.px(8);
                if (event.getClickCount() == (disclosure ? 1 : 2)) {
                    list.setSelectedIndex(index);
                    reveal();
                }
            }
        });
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        refreshDensity();
        filterSymbols();
    }

    void open() {
        editor.editorUiController.prepareDialog(this, 420, 430);
        pack();
        int inset = WorkbenchStyle.px(24);
        setLocation(editor.getX() + Math.max(0, editor.getWidth() - getWidth() - inset),
            editor.getY() + Math.min(WorkbenchStyle.px(74), Math.max(0, editor.getHeight() - getHeight())));
        setVisible(true);
        SwingUtilities.invokeLater(() -> { if (isShowing()) filter.requestFocusInWindow(); });
    }

    private void bindNavigation(String action, int key, int direction) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(key, InputEvent.ALT_DOWN_MASK), action);
        getRootPane().getActionMap().put(action, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { navigate(direction); }
        });
    }

    private void navigate(int direction) {
        int count = destinations.size();
        if (count < 2 || !canReveal(false)) return;
        Row selected = list.getSelectedValue();
        Row target;
        if (selected != null && selected.header()) {
            var declarations = selected.group().declarations();
            target = new Row(selected.group(), direction < 0 ? declarations.getLast() : declarations.getFirst());
        } else {
            int index = destinations.indexOf(selected);
            int next = index < 0 ? (direction < 0 ? count - 1 : 0) : Math.floorMod(index + direction, count);
            target = destinations.get(next);
        }
        if (target.group().repeated() && !expanded.contains(target.group().first())) setGroupExpanded(target.group(), true);
        list.setSelectedValue(target, true);
        reveal();
    }

    private void setGroupExpanded(Group group, boolean open) {
        int header = model.indexOf(new Row(group, null));
        if (header < 0) return;
        int count = group.declarations().size();
        int height = count * list.getFixedCellHeight();
        var first = group.first();
        var change = groupMotion.beforeChange(first, list.getCellBounds(header, header), open ? 0 : height, !open);
        if (open) {
            expanded.add(first);
            model.addAll(header + 1, group.declarations().stream().map(symbol -> new Row(group, symbol)).toList());
        } else {
            expanded.remove(first);
            model.removeRange(header + 1, header + count);
        }
        groupMotion.afterChange(change, open ? height : 0);
        list.repaint();
    }

    void refreshDensity() {
        Font font = list.getFont();
        if (font == null) return;
        groupMotion.stop();
        var config = editor.configManager;
        double zoom = config.getUiZoom();
        int inset = UiZoom.scale(8, zoom);
        content.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        var metrics = list.getFontMetrics(font);
        int rowHeight = config.getUiDensity().treeHeight(metrics, zoom);
        list.setFixedCellHeight(Math.max(rowHeight, metrics.getHeight() + UiZoom.scale(4, zoom)));
        state.setBorder(BorderFactory.createEmptyBorder(UiZoom.scale(4, zoom), 0, UiZoom.scale(5, zoom), 0));
        revalidate();
    }

    void update(FileBuffer buffer, VersionedTextSnapshot text, List<SymbolService.Symbol> values) {
        String name = buffer == null ? null : buffer.getDisplayName();
        if (!Objects.equals(file.getText(), name)) {
            file.setText(name);
            file.setToolTipText(name == null ? null : "File: " + name);
            file.setVisible(name != null);
        }
        if (this.buffer == buffer && this.text == text && this.symbols == values) return;
        this.buffer = buffer;
        this.text = text;
        if (this.symbols != values) {
            groups = groupDeclarations(values.subList(0, Math.min(values.size(), SYMBOL_LIMIT)));
            expanded.clear();
        }
        this.symbols = values;
        filterSymbols();
    }

    private static List<Group> groupDeclarations(List<SymbolService.Symbol> symbols) {
        var parents = new ArrayDeque<SymbolService.Symbol>();
        var groups = new LinkedHashMap<GroupKey, List<SymbolService.Symbol>>();
        for (var symbol : symbols) {
            int level = symbol.getLevel();
            while (!parents.isEmpty() && parents.getLast().getLevel() >= level) parents.removeLast();
            var key = new GroupKey(parents.peekLast(), symbol.getName(), symbol.getKind(), level);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(symbol);
            parents.addLast(symbol);
        }
        return groups.values().stream().map(Group::new).toList();
    }

    private void filterSymbols() {
        groupMotion.stop();
        String query = filter.getText().strip().toLowerCase(Locale.ROOT);
        var selected = list.getSelectedValue();
        var visible = new ArrayList<Row>();
        var matches = new ArrayList<Row>();
        for (var group : groups) {
            if (!query.isEmpty() && !group.name().toLowerCase(Locale.ROOT).contains(query)) continue;
            if (group.repeated()) visible.add(new Row(group, null));
            boolean showLines = !group.repeated() || expanded.contains(group.first());
            for (var declaration : group.declarations()) {
                var row = new Row(group, declaration);
                matches.add(row);
                if (showLines) visible.add(row);
            }
        }
        destinations = matches;
        model.clear();
        model.addAll(visible);
        list.setSelectedValue(selected, true);

        if (matches.isEmpty()) {
            WorkbenchStyle.emptyText(list, emptyText());
            state.setVisible(false);
        } else {
            list.getAccessibleContext().setAccessibleDescription(LIST_DESCRIPTION);
            String count = matches.size() == symbols.size() ? matches.size() + (matches.size() == 1 ? " symbol" : " symbols")
                : matches.size() + " of " + symbols.size() + " symbols";
            state.setText(count);
            state.setVisible(true);
        }
        list.repaint();
    }

    private String emptyText() {
        if (buffer == null) return "Open a file to see symbols";
        if (buffer.isLargeFile()) return "Unavailable in large-file mode";
        return symbols.isEmpty() ? "No symbols available" : "No matching symbols";
    }

    private void selectFirstIfNeeded() {
        if (list.isSelectionEmpty() && !model.isEmpty()) list.setSelectedIndex(0);
    }

    private static int rowIndent(Row row) {
        int level = Math.min(6, row.group().first().getLevel() - 1);
        int indent = WorkbenchStyle.px(8 + 8 * level);
        return row.group().repeated() && !row.header() ? indent + WorkbenchIcons.NEXT.getIconWidth() + WorkbenchStyle.px(8) : indent;
    }

    private String describeRow(Row row) {
        if (row.header()) return (expanded.contains(row.group().first()) ? "Collapse " : "Expand ") + row;
        var symbol = row.declaration();
        return symbol.getKind() + " · Line " + symbol.getLine() + " · " + symbol.getName();
    }

    private final class SymbolRow extends JPanel implements ListCellRenderer<Row> {
        private final JLabel name = new JLabel();
        private final JLabel line = new JLabel();

        SymbolRow() {
            super(new BorderLayout());
            name.putClientProperty("html.disable", true);
            add(name, BorderLayout.CENTER);
            add(line, BorderLayout.EAST);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Row> owner,
                Row row, int index, boolean selected, boolean focused) {
            var group = row.group();
            var symbol = row.header() ? group.first() : row.declaration();
            var background = selected ? owner.getSelectionBackground() : owner.getBackground();
            var foreground = selected ? owner.getSelectionForeground() : owner.getForeground();
            var muted = editor.configManager.getMutedForegroundColor();
            setOpaque(true);
            setBackground(background);
            setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 2, 0, 0, focused ? editor.configManager.getFocusColor() : background),
                BorderFactory.createEmptyBorder(0, rowIndent(row), 0, WorkbenchStyle.px(8))));
            name.setText(group.repeated() && !row.header() ? "Line " + symbol.getLine() : symbol.getName());
            name.setIcon(row.header() ? (expanded.contains(group.first()) ? WorkbenchIcons.CHEVRON_DOWN : WorkbenchIcons.NEXT) : null);
            name.setFont(owner.getFont());
            name.setForeground(foreground);
            line.setText(row.header() ? group.declarations().size() + " declarations"
                : group.repeated() ? "" : Integer.toString(symbol.getLine()));
            line.setFont(owner.getFont());
            line.setForeground(selected ? foreground : AccessibilitySupport.readableText(muted, background));
            line.setBorder(BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(8), 0, 0));
            getAccessibleContext().setAccessibleName(describeRow(row));
            return this;
        }
    }

    void revealAgent() { reveal(true); }
    private void reveal() { reveal(false); }

    private boolean canReveal(boolean agent) {
        return buffer != null && (agent || !editor.agentOwnsEditor()) && buffer == editor.getCurrentBuffer()
            && text == buffer.textSnapshot();
    }

    private void reveal(boolean agent) {
        var row = list.getSelectedValue();
        if (row == null || !canReveal(agent)) return;
        if (row.header()) {
            setGroupExpanded(row.group(), !expanded.contains(row.group().first()));
            return;
        }
        var symbol = row.declaration();
        try {
            int line = symbol.getLine() - 1;
            if (line < 0 || line >= editor.writingArea.getLineCount()) return;
            int offset = editor.writingArea.getLineStartOffset(line);
            if (editor.writingArea.getCaretPosition() != offset) editor.recordJumpPosition();
            editor.writingArea.setCaretPosition(offset);
            var bounds = editor.writingArea.modelToView2D(offset);
            if (bounds != null) editor.writingArea.scrollRectToVisible(bounds.getBounds());
            if (agent) editor.requestActivePaneFocus();
        } catch (BadLocationException unavailable) {
            state.setText("Symbol location unavailable. Wait for Outline to refresh.");
            state.setVisible(true);
        }
    }

    @Override public void dispose() {
        groupMotion.stop();
        boolean focused = isFocused();
        if (editor.outlineDialog == this) editor.outlineDialog = null;
        super.dispose();
        if (focused && editor.isShowing() && !editor.closingDown) editor.requestActivePaneFocus();
    }
}
