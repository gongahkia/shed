package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

final class KeymapInspectorDialog extends JDialog {
    private static final KeymapOverlay.Binding VIM_DISPATCHER =
        new KeymapOverlay.Binding(null, "vim", "", "Vim mode dispatcher", "Profile", "");

    private final Texteditor editor;
    private final JTextField searchField;
    private final JComboBox<String> scopeField;
    private final JTextField lhsField;
    private final JTextField rhsField;
    private final DefaultTableModel tableModel;
    private final JTable table;
    private final RowGroupMotion vimMotion;
    private List<KeymapOverlay.Binding> visibleBindings = List.of();
    private boolean vimExpanded;
    private boolean suppressRecordedTyped;
    private final JLabel feedback = new JLabel("Select a shortcut to edit it, or record a new shortcut.");
    private final JToggleButton record = FlatWorkbenchControls.toggle("Record shortcut");
    private final JButton edit = FlatWorkbenchControls.button("Edit Selected");
    private final JButton reset = FlatWorkbenchControls.button("Reset Selected");

    static void showFor(Texteditor editor) {
        showFor(editor, "");
    }

    static void showFor(Texteditor editor, String query) {
        var dialog = new KeymapInspectorDialog(editor);
        if (query != null && !query.isBlank()) dialog.searchField.setText(query.strip());
        dialog.setVisible(true);
    }

    private KeymapInspectorDialog(Texteditor editor) {
        super(editor, "Keyboard Shortcuts", false);
        this.editor = editor;
        this.searchField = FlatWorkbenchControls.search("Search shortcuts");
        searchField.setName("shortcuts.search");
        AccessibilitySupport.describe(searchField, "Keymap search", "Search effective keybindings by scope, key, mapping, source, or status.");
        var scopes = new ArrayList<>(List.of("global", "plain", "emacs", "vim"));
        scopes.addAll(KeymapOverlay.VIM_MODE_SCOPES);
        this.scopeField = new JComboBox<>(scopes.toArray(String[]::new));
        var scopeRenderer = new DefaultListCellRenderer();
        scopeField.setRenderer((list, scope, index, selected, focused) -> {
            var label = (JLabel) scopeRenderer.getListCellRendererComponent(list, scopeLabel(scope), index, selected, focused);
            if (index >= 0 && KeymapOverlay.VIM_MODE_SCOPES.contains(scope)) {
                label.setBorder(BorderFactory.createCompoundBorder(label.getBorder(),
                    BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(12), 0, 0)));
            }
            return label;
        });
        scopeField.setSelectedItem(editor.configManager.getKeymapProfile().configValue());
        AccessibilitySupport.describe(scopeField, "Keybinding scope", "Vim applies to all Vim modes. Choose a nested mode to override its binding.");
        this.lhsField = FlatWorkbenchControls.textField("<mod-s-k>");
        lhsField.setToolTipText("Enter one shortcut. Mod means Cmd on macOS and Ctrl elsewhere.");
        AccessibilitySupport.describe(lhsField, "Keybinding key", "Key or supported key token to override.");
        this.rhsField = FlatWorkbenchControls.textField("action:name");
        AccessibilitySupport.describe(rhsField, "Keybinding mapping", "action:name, command:Ex command, nop, or a legacy Vim key sequence.");
        this.tableModel = new DefaultTableModel(new Object[] {"Scope", "Key", "Mapping", "Source", "Status"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        this.table = new JTable(tableModel) {
            @Override protected void paintComponent(Graphics graphics) {
                if (!vimMotion.paint(graphics, super::paintComponent)) super.paintComponent(graphics);
            }

            @Override protected void processMouseEvent(MouseEvent event) {
                MouseEvent adjusted = vimMotion.mouseEvent(event);
                if (adjusted != null) super.processMouseEvent(adjusted);
                if (adjusted == null || adjusted.isConsumed()) event.consume();
            }

            @Override public String getToolTipText(MouseEvent event) {
                Point point = new Point(event.getX(), vimMotion.modelY(event.getY()));
                int row = rowAtPoint(point), column = columnAtPoint(point);
                if (row < 0 || column < 0) return null;
                if (visibleBindings.get(row) == VIM_DISPATCHER) return vimExpanded ? "Collapse Vim shortcuts" : "Expand Vim shortcuts";
                String value = String.valueOf(getValueAt(row, column));
                return value.regionMatches(true, 0, "<html>", 0, 6) ? " " + value : value;
            }
        };
        vimMotion = new RowGroupMotion(table, editor.getRootPane());
        table.setToolTipText("");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setName("shortcuts.bindings");
        WorkbenchStyle.emptyText(table, "No shortcuts match your search");
        AccessibilitySupport.describe(table, "Effective keybindings", "Searchable active profile bindings and user overlays, including override and shadowing status.");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        var content = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, WorkbenchStyle.px(8)));
        int inset = WorkbenchStyle.px(12);
        content.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(content);
        add(searchBar(), BorderLayout.NORTH);
        add(bindings(), BorderLayout.CENTER);
        add(shortcutForm(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1000, 570);
        pack();
        setLocationRelativeTo(editor);
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) { searchField.requestFocusInWindow(); }
        });
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refreshTable(); }
            @Override public void removeUpdate(DocumentEvent event) { refreshTable(); }
            @Override public void changedUpdate(DocumentEvent event) { refreshTable(); }
        });
        lhsField.setName("shortcuts.key");
        rhsField.setName("shortcuts.mapping");
        record.setName("shortcuts.record");
        installRecording();
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || table.rowAtPoint(event.getPoint()) < 0) return;
                if (selectedBinding() == VIM_DISPATCHER) {
                    if (event.getClickCount() == 1) toggleVimBindings();
                } else if (event.getClickCount() == 2 && edit.isEnabled()) {
                    editSelected();
                }
            }
        });
        table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "edit-shortcut");
        table.getActionMap().put("edit-shortcut", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (selectedBinding() == VIM_DISPATCHER) toggleVimBindings();
                else if (edit.isEnabled()) editSelected();
            }
        });
        table.getSelectionModel().addListSelectionListener(event -> updateSelectionActions());
        lhsField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { showConflicts(); }
            @Override public void removeUpdate(DocumentEvent event) { showConflicts(); }
            @Override public void changedUpdate(DocumentEvent event) { showConflicts(); }
        });
        scopeField.addActionListener(event -> showConflicts());
        refreshTable();
    }

    private JPanel searchBar() {
        JButton refresh = FlatWorkbenchControls.button("Refresh");
        refresh.addActionListener(event -> refreshTable());
        edit.addActionListener(event -> editSelected());
        reset.addActionListener(event -> resetSelected());
        int gap = WorkbenchStyle.px(8);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.TRAILING, gap, 0));
        tools.add(edit);
        tools.add(reset);
        tools.add(refresh);
        JPanel panel = new JPanel(new BorderLayout(WorkbenchStyle.px(8), 0));
        panel.add(searchField, BorderLayout.CENTER);
        panel.add(tools, BorderLayout.EAST);
        return panel;
    }

    private JScrollPane bindings() {
        int[] widths = {140, 125, 320, 125, 160};
        for (int index = 0; index < widths.length; index++)
            table.getColumnModel().getColumn(index).setPreferredWidth(WorkbenchStyle.px(widths[index]));
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public java.awt.Component getTableCellRendererComponent(JTable source, Object value,
                    boolean selected, boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                putClientProperty("html.disable", true);
                int padding = WorkbenchStyle.px(8);
                var binding = visibleBindings.get(row);
                boolean scope = source.convertColumnIndexToModel(column) == 0;
                setIcon(scope && binding == VIM_DISPATCHER
                    ? (vimExpanded ? WorkbenchIcons.CHEVRON_DOWN : WorkbenchIcons.NEXT) : null);
                int indent = scope && isVimBinding(binding) && searchField.getText().isBlank() ? WorkbenchStyle.px(8) : 0;
                setBorder(BorderFactory.createCompoundBorder(getBorder(),
                    BorderFactory.createEmptyBorder(0, padding + indent, 0, padding)));
                return this;
            }
        });
        var header = table.getTableHeader();
        var defaultHeader = header.getDefaultRenderer();
        header.setDefaultRenderer((source, value, selected, focused, row, column) -> {
            var component = defaultHeader.getTableCellRendererComponent(source, value, selected, focused, row, column);
            if (component instanceof JLabel label) {
                label.setHorizontalAlignment(JLabel.LEADING);
                label.setBorder(BorderFactory.createCompoundBorder(label.getBorder(),
                    BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(8), 0, 0)));
            }
            return component;
        });
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(editor.configManager.getSubtleBorderColor()));
        return scroll;
    }

    private JPanel shortcutForm() {
        JPanel fields = new JPanel(new GridBagLayout());
        addField(fields, "Scope", scopeField, 0, 0.18);
        addField(fields, "Key", lhsField, 1, 0.27);
        addField(fields, "Mapping", rhsField, 2, 0.55);

        String actionPrompt = "Choose action…";
        JComboBox<String> actions = new JComboBox<>();
        actions.addItem(actionPrompt);
        for (String action : KeymapOverlay.actionNames()) actions.addItem(action);
        actions.setPrototypeDisplayValue("Choose an action…");
        AccessibilitySupport.describe(actions, "Available editor actions", "Choose an action to populate the mapping field.");
        actions.addActionListener(event -> {
            if (actions.getSelectedIndex() > 0) rhsField.setText("action:" + actions.getSelectedItem());
        });
        JButton save = FlatWorkbenchControls.button("Save Overlay");
        save.addActionListener(event -> saveOverlay());
        JButton close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());

        int gap = WorkbenchStyle.px(8);
        JPanel buttons = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, gap, WorkbenchStyle.px(4))));
        buttons.add(record);
        buttons.add(actions);
        buttons.add(save);
        buttons.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { buttons.revalidate(); }
        });
        JPanel closing = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, WorkbenchStyle.px(4)));
        closing.add(close);
        JPanel commandRow = new JPanel(new BorderLayout(0, 0));
        commandRow.add(buttons, BorderLayout.CENTER);
        commandRow.add(closing, BorderLayout.EAST);
        feedback.putClientProperty("shed.muted", true);
        feedback.setToolTipText(feedback.getText());
        feedback.addPropertyChangeListener("text", event -> feedback.setToolTipText(feedback.getText()));
        JPanel form = new JPanel(new BorderLayout(0, WorkbenchStyle.px(4)));
        form.add(fields, BorderLayout.NORTH);
        form.add(commandRow, BorderLayout.CENTER);
        form.add(feedback, BorderLayout.SOUTH);
        return form;
    }

    private static void addField(JPanel fields, String name, JComponent control, int column, double weight) {
        JLabel label = new JLabel(name);
        label.setLabelFor(control);
        JPanel field = new JPanel(new BorderLayout(0, WorkbenchStyle.px(4)));
        field.add(label, BorderLayout.NORTH);
        field.add(control, BorderLayout.CENTER);
        GridBagConstraints cell = new GridBagConstraints();
        cell.gridx = column;
        cell.gridy = 0;
        cell.weightx = weight;
        cell.fill = GridBagConstraints.BOTH;
        cell.insets = new Insets(0, column == 0 ? 0 : WorkbenchStyle.px(8), 0, 0);
        fields.add(field, cell);
    }

    private void installRecording() {
        record.addActionListener(event -> {
            if (!record.isSelected()) return;
            feedback.setText("Press a modified shortcut or function key. Escape cancels recording.");
            lhsField.requestFocusInWindow();
        });
        lhsField.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent event) {
                if (!record.isSelected()) return;
                event.consume();
                if (event.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    record.setSelected(false);
                    feedback.setText("Recording cancelled.");
                    return;
                }
                String captured = ShortcutEditing.capture(event);
                if (captured == null) return;
                suppressRecordedTyped = true;
                lhsField.setText(captured);
                record.setSelected(false);
                showConflicts();
            }
            @Override public void keyTyped(KeyEvent event) {
                if (record.isSelected() || suppressRecordedTyped) event.consume();
            }
            @Override public void keyReleased(KeyEvent event) { suppressRecordedTyped = false; }
        });
    }

    private void refreshTable() {
        vimMotion.stop();
        KeymapOverlay.Binding selected = selectedBinding();
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<KeymapOverlay.Binding> bindings = editor.getEffectiveKeybindings();
        var matches = new ArrayList<KeymapOverlay.Binding>();
        if (query.isEmpty() && editor.configManager.getKeymapProfile() == KeymapProfile.VIM) {
            matches.add(VIM_DISPATCHER);
        }
        if (vimExpanded || !query.isEmpty()) {
            for (var binding : bindings) {
                if (isVimBinding(binding) && KeymapOverlay.matches(binding, query)) matches.add(binding);
            }
        }
        for (var binding : bindings) {
            if (!isVimBinding(binding) && KeymapOverlay.matches(binding, query)) matches.add(binding);
        }
        addMenuBindings(matches, query);
        visibleBindings = List.copyOf(matches);
        tableModel.setRowCount(0);
        for (KeymapOverlay.Binding binding : visibleBindings) {
            String status = binding == VIM_DISPATCHER
                ? (vimExpanded ? "Expanded" : "Click or press Enter to expand") : binding.status();
            String scope = binding == VIM_DISPATCHER ? "Vim" : scopeLabel(binding.scope());
            tableModel.addRow(new Object[] {scope, binding.lhs(), binding.mapping(), binding.source(), status});
        }
        int row = selected == null ? -1 : visibleBindings.indexOf(selected);
        if (row >= 0) table.setRowSelectionInterval(row, row);
        updateSelectionActions();
    }

    private static boolean isVimBinding(KeymapOverlay.Binding binding) {
        return binding.source().equals(VimBindingReference.SOURCE);
    }

    private static String scopeLabel(String scope) {
        if (scope == null || scope.isEmpty()) return "";
        if (scope.equals("vim")) return "Vim (all modes)";
        String name = Character.toUpperCase(scope.charAt(0)) + scope.substring(1).replace('_', ' ');
        return KeymapOverlay.VIM_MODE_SCOPES.contains(scope) ? "Vim › " + name : name;
    }

    private void toggleVimBindings() {
        var change = vimMotion.beforeChange(VIM_DISPATCHER, table.getCellRect(0, 0, true), vimRowsHeight(), vimExpanded);
        vimExpanded = !vimExpanded;
        refreshTable();
        vimMotion.afterChange(change, vimRowsHeight());
    }

    private int vimRowsHeight() {
        int rows = (int) visibleBindings.stream().filter(KeymapInspectorDialog::isVimBinding).count();
        return rows * table.getRowHeight();
    }

    private void addMenuBindings(List<KeymapOverlay.Binding> matches, String query) {
        var bar = editor.getJMenuBar();
        if (bar == null) return;
        for (int index = 0; index < bar.getMenuCount(); index++) addMenuBindings(bar.getMenu(index), matches, query);
    }

    private void addMenuBindings(JMenu menu, List<KeymapOverlay.Binding> matches, String query) {
        if (menu == null) return;
        for (int index = 0; index < menu.getItemCount(); index++) {
            JMenuItem item = menu.getItem(index);
            if (item instanceof JMenu submenu) {
                addMenuBindings(submenu, matches, query);
            } else if (item != null && item.getAccelerator() != null) {
                KeyStroke stroke = item.getAccelerator();
                int modifiers = stroke.getModifiers() & ShortcutKey.MASK;
                String key = new ShortcutKey(stroke.getKeyCode(), modifiers, false).token();
                var binding = new KeymapOverlay.Binding(null, "menu", key, item.getText(), menu.getText(),
                    item.isEnabled() ? "Menu shortcut" : "Unavailable");
                if (KeymapOverlay.matches(binding, query)) matches.add(binding);
            }
        }
    }

    private KeymapOverlay.Binding selectedBinding() {
        int row = table.getSelectedRow();
        return row >= 0 && row < visibleBindings.size() ? visibleBindings.get(row) : null;
    }

    private void updateSelectionActions() {
        KeymapOverlay.Binding binding = selectedBinding();
        edit.setEnabled(binding != null && binding.configKey() != null);
        reset.setEnabled(binding != null && binding.source().equals("User overlay"));
    }

    private void editSelected() {
        KeymapOverlay.Binding binding = selectedBinding();
        if (binding == null) {
            JOptionPane.showMessageDialog(this, "Select a binding to customize", "Keymap Inspector", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (binding.configKey() == null) {
            JOptionPane.showMessageDialog(this, "This is a built-in key sequence. Create a single shortcut using an action or command.", "Keymap Inspector", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        scopeField.setSelectedItem(binding.scope());
        lhsField.setText(binding.lhs());
        rhsField.setText(binding.mapping());
        rhsField.requestFocusInWindow();
    }

    private void showConflicts() {
        var conflicts=ShortcutEditing.conflicts(editor.getEffectiveKeybindings(),String.valueOf(scopeField.getSelectedItem()),lhsField.getText());
        feedback.setText(conflicts.isEmpty()?"No matching shortcut in this scope or global fallback.":"Existing mapping: "+conflicts.stream().map(b->b.scope()+" · "+b.mapping()).distinct().collect(java.util.stream.Collectors.joining("; ")));
    }

    private void saveOverlay() {
        String scope=String.valueOf(scopeField.getSelectedItem()),key="keybind."+scope+"."+lhsField.getText();
        String invalid=KeymapOverlay.validate(key,rhsField.getText());
        if(invalid!=null){feedback.setText(invalid);return;}
        var conflicts=ShortcutEditing.conflicts(editor.getEffectiveKeybindings(),scope,lhsField.getText());
        if(!conflicts.isEmpty()&&JOptionPane.showConfirmDialog(this,"This shortcut already has a mapping in this scope or global fallback. Save this override?","Override shortcut",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        String result = editor.setKeybindingPersistent(String.valueOf(scopeField.getSelectedItem()), lhsField.getText(), rhsField.getText());
        if (result.startsWith("Error")) {
            JOptionPane.showMessageDialog(this, result, "Keymap Inspector", JOptionPane.ERROR_MESSAGE);
            return;
        }
        refreshTable();
        feedback.setText(result);
    }

    private void resetSelected() {
        KeymapOverlay.Binding binding = selectedBinding();
        if (binding == null || !binding.source().equals("User overlay")) {
            JOptionPane.showMessageDialog(this, "Select a user overlay to reset", "Keymap Inspector", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String result = editor.resetKeybindingPersistent(binding.scope(), binding.lhs());
        if (result.startsWith("Error")) {
            JOptionPane.showMessageDialog(this, result, "Keymap Inspector", JOptionPane.ERROR_MESSAGE);
            return;
        }
        refreshTable();
    }
}
