package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.LinkedHashSet;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Two-way typed settings editor; TOML remains canonical. */
final class SettingsEditorDialog extends JDialog {
    private record DialogTheme(Color surface, Color raised, Color field, Color border, Color foreground, Color muted,
                               Color accent, Color selection, Color selectionText) {
        static DialogTheme from(ConfigManager config) {
            Color surface = config.getNormalColor();
            Color foreground = config.getEditorForeground();
            return new DialogTheme(surface, config.getRaisedSurfaceColor(), config.getFloatingSurfaceColor(),
                config.getSubtleBorderColor(), foreground, config.getMutedForegroundColor(), config.getFocusColor(),
                config.getSelectionColor(), config.getSelectionTextColor());
        }
    }

    private final Texteditor editor;
    private final SettingsApplication application;
    private final JTextField search = FlatWorkbenchControls.search("Search settings");
    private final JList<String> categories = new JList<>();
    private final JCheckBox modifiedOnly = new JCheckBox("Modified only");
    private final javax.swing.JTextArea feedback = new javax.swing.JTextArea(1, 0);
    private final JLabel count = new JLabel();
    private final java.util.Map<String, String> drafts = new java.util.HashMap<>();
    private final java.util.Set<String> invalidKeys = new java.util.HashSet<>();
    private final java.util.Map<String, JButton> resetButtons = new java.util.HashMap<>();
    private final SettingsRows settings = new SettingsRows();
    private JScrollPane settingsScroll;
    private final Timer searchRefresh = new Timer(120, event -> { resetScroll(); refresh(); });
    private int laidOutDetailWidth = -1;
    private DialogTheme theme;
    private boolean refreshing;

    static void showFor(Texteditor editor) { showFor(editor, ""); }
    static void showFor(Texteditor editor, String query) { new SettingsEditorDialog(editor, query).setVisible(true); }
    static void refreshOpen(Texteditor editor) {
        for (var window : editor.getOwnedWindows()) {
            if (window instanceof SettingsEditorDialog dialog && dialog.isShowing()) dialog.refresh();
        }
    }

    private SettingsEditorDialog(Texteditor editor, String query) {
        super(editor, "Settings", false);
        this.editor = editor;
        this.application = editor.settingsApplication;
        search.setText(query == null ? "" : query);
        theme = DialogTheme.from(editor.configManager);
        settings.addPropertyChangeListener("font", event -> {
            laidOutDetailWidth = -1;
            SwingUtilities.invokeLater(this::updateDetailWidths);
        });
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        add(categorySidebar(), BorderLayout.WEST);
        JPanel preferences = new JPanel(new BorderLayout());
        preferences.add(header(), BorderLayout.NORTH);
        preferences.add(content(), BorderLayout.CENTER);
        add(preferences, BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1040, 650);
        pack();
        setLocationRelativeTo(editor);
        searchRefresh.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchRefresh.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchRefresh.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchRefresh.restart(); }
        });
        categories.addListSelectionListener(event -> {
            if (!refreshing && !event.getValueIsAdjusting()) { resetScroll(); refresh(); }
        });
        modifiedOnly.addActionListener(event -> { resetScroll(); refresh(); });
        populateCategories();
        refresh();
        applyTheme(this);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent event) { search.requestFocusInWindow(); }
        });
    }

    private JPanel header() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(uiPixels(12), uiPixels(12), 0, uiPixels(12)));
        search.setName("settings.search");
        AccessibilitySupport.describe(search, "Search settings", "Filter settings by name, category, or description.");
        panel.add(search, BorderLayout.NORTH);
        JPanel filters = new JPanel(new BorderLayout(uiPixels(8), 0));
        modifiedOnly.setName("settings.modifiedOnly");
        modifiedOnly.setToolTipText("Show settings whose saved values differ from Shed’s defaults.");
        AccessibilitySupport.describe(modifiedOnly, "Modified settings only", modifiedOnly.getToolTipText());
        count.putClientProperty("shed.muted", true);
        filters.add(modifiedOnly, BorderLayout.WEST);
        filters.add(count, BorderLayout.EAST);
        panel.add(filters, BorderLayout.CENTER); return panel;
    }

    private JScrollPane categorySidebar() {
        categories.setName("settings.categories");
        categories.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        categories.setVisibleRowCount(0);
        AccessibilitySupport.describe(categories, "Settings categories", "Choose a group of settings, or All settings to search every group.");
        JScrollPane sidebar = new JScrollPane(categories, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override public Dimension getPreferredSize() {
                int available = SettingsEditorDialog.this.getContentPane().getWidth();
                int width = available > 0 ? Math.min(uiPixels(180), available / 3) : uiPixels(180);
                return new Dimension(width, super.getPreferredSize().height);
            }
        };
        sidebar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 0, 1, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(uiPixels(12), 0, uiPixels(8), 0)));
        return sidebar;
    }

    private JPanel content() {
        settingsScroll = new JScrollPane(settings);
        settingsScroll.setBorder(BorderFactory.createEmptyBorder(uiPixels(8), uiPixels(12), uiPixels(8), uiPixels(12)));
        settingsScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        settingsScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent event) { updateDetailWidths(); }
        });
        JPanel panel = new JPanel(new BorderLayout()); panel.add(settingsScroll); return panel;
    }

    private JPanel actions() {
        JPanel panel = new JPanel(new BorderLayout(uiPixels(8), 0));
        JButton options = FlatWorkbenchControls.button("More…");
        options.addActionListener(event -> {
            var menu = new PopupMotion.Menu(getRootPane());
            addAction(menu, "Open TOML", editor::openSettingsBuffer);
            addAction(menu, "Language Services", editor::showLanguageServices);
            editor.editorUiController.applyUiTheme(menu);
            menu.show(options, 0, -menu.getPreferredSize().height);
        });
        panel.add(options, BorderLayout.WEST);
        JButton close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        panel.add(close, BorderLayout.EAST);
        feedback.setEditable(false); feedback.setLineWrap(true); feedback.setWrapStyleWord(true);
        feedback.setOpaque(false); feedback.setName("settings.feedback");
        AccessibilitySupport.describe(feedback, "Settings result", "Saved updates and validation errors. Invalid values remain available to correct.");
        JScrollPane message = new JScrollPane(feedback, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        message.setBorder(BorderFactory.createEmptyBorder());
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(uiPixels(6), uiPixels(12), uiPixels(8), uiPixels(12))));
        panel.add(message, BorderLayout.CENTER);
        return panel;
    }

    private static void addAction(javax.swing.JPopupMenu menu, String name, Runnable action) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(event -> action.run());
        menu.add(item);
    }

    private void populateCategories() {
        String selected = categories.getSelectedValue();
        boolean wasRefreshing = refreshing; refreshing = true;
        try {
            javax.swing.DefaultListModel<String> model = new javax.swing.DefaultListModel<>();
            model.addElement("All settings");
            LinkedHashSet<String> values = new LinkedHashSet<>();
            for (var descriptor : application.search("")) values.add(descriptor.category());
            values.stream().sorted().forEach(model::addElement);
            categories.setModel(model);
            if (selected != null) categories.setSelectedValue(selected, true);
            if (categories.getSelectedIndex() < 0) categories.setSelectedIndex(0);
        } finally { refreshing = wasRefreshing; }
    }

    private void refresh() {
        if (refreshing) return;
        int scrollY = settingsScroll == null ? 0 : settingsScroll.getViewport().getViewPosition().y;
        Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        String focusedKey = focused instanceof JComponent component
            ? (String) component.getClientProperty("shed.setting.key") : null;
        refreshing = true;
        try {
            theme = DialogTheme.from(editor.configManager);
            String category = categories.getSelectedIndex() > 0 ? categories.getSelectedValue() : null;
            var catalog = application.search("");
            var keys = new java.util.HashSet<String>();
            for (var descriptor : catalog) keys.add(descriptor.key());
            resetButtons.keySet().retainAll(keys);
            List<SettingsApplication.Setting> descriptors = application.search(search.getText()).stream()
                .filter(d -> category == null || category.equals(d.category()))
                .filter(d -> !modifiedOnly.isSelected() || !d.currentValue().equals(d.defaultValue())).toList();
            boolean restyle = settings.showRows(catalog, descriptors,
                List.of(theme, editor.resolveUiFont(), editor.configManager.getUiZoom(), editor.configManager.getUiDensity()),
                this::createDescriptor, new Insets(uiPixels(2), uiPixels(2), uiPixels(2), uiPixels(2)));
            count.setText(descriptors.size() + (descriptors.size() == 1 ? " setting" : " settings"));
            if (restyle) {
                laidOutDetailWidth = -1;
                applyTheme(settings);
                editor.editorUiController.applyUiFont(settings);
            }
            if (settingsScroll != null) SwingUtilities.invokeLater(() -> {
                updateDetailWidths();
                int max = Math.max(0, settings.getPreferredSize().height - settingsScroll.getViewport().getHeight());
                settingsScroll.getViewport().setViewPosition(new java.awt.Point(0, Math.min(scrollY, max)));
                if (focusedKey != null) {
                    JComponent control = settingControl(settings, focusedKey);
                    if (control != null && control.isShowing()) control.requestFocusInWindow();
                }
            });
        } finally {
            refreshing = false;
        }
    }

    /**
     * An agent changing one setting the way a person would: it types the key into the search field, moves to the
     * setting's control and changes it there, so the person sees each step. Reports the outcome through done.
     */
    static void agentSet(Texteditor editor, String key, String value, String agent, boolean motion, java.util.function.Consumer<String> done) {
        var known = editor.settingsApplication.search(key).stream().filter(s -> s.key().equals(key)).findFirst().orElse(null);
        if (known == null) { done.accept(key + ": Error: unknown setting"); return; }
        SettingsEditorDialog dialog = null;
        for (var window : editor.getOwnedWindows()) if (window instanceof SettingsEditorDialog open && open.isShowing()) dialog = open;
        if (dialog == null) { dialog = new SettingsEditorDialog(editor, ""); dialog.setVisible(true); }
        dialog.toFront();
        dialog.runAgentSet(known, value, agent, motion, done);
    }

    /** The protected setting the person just allowed an agent to change, while that change is applied. */
    private String confirmedKey;

    private void runAgentSet(SettingsApplication.Setting setting, String value, String agent, boolean motion, java.util.function.Consumer<String> done) {
        var presence = editor.agentPresence();
        String key = setting.key();
        modifiedOnly.setSelected(false);
        if (categories.getModel().getSize() > 0) categories.setSelectedIndex(0);
        search.setText("");
        presence.showAt(search, new java.awt.Point(search.getWidth() / 2, search.getHeight() / 2), agent, motion);
        int[] typed = {0};
        long[] started = {System.nanoTime()};
        Timer[] step = {null};
        step[0] = new Timer(motion ? 30 : 1, event -> {
            if (!isDisplayable()) { step[0].stop(); done.accept(key + ": Error: Settings closed"); return; }
            if (typed[0] < key.length()) {
                typed[0] = motion ? typed[0] + 1 : key.length();
                search.setText(key.substring(0, typed[0]));
                presence.frame(1, true); presence.activity("writing", typed[0] / (double) key.length());
                return;
            }
            JComponent control = settingControl(settings, key);
            if (control == null || !control.isShowing()) {
                if (System.nanoTime() - started[0] > 4_000_000_000L) { step[0].stop(); presence.settle(); done.accept(key + ": Error: the setting did not appear"); }
                return;
            }
            step[0].stop();
            control.scrollRectToVisible(new java.awt.Rectangle(0, 0, control.getWidth(), control.getHeight()));
            presence.glideTo(control, new java.awt.Point(control.getWidth() / 2, control.getHeight() / 2), agent, motion, "writing");
            Timer apply = new Timer(motion ? 450 : 1, e -> {
                if (ConfigSettingsApplication.agentMayChange(key)) { done.accept(applyAgentValue(control, key, value)); return; }
                // Settings that run programs or loosen protections (agent.*, commands, paths, trust…) are the person's call.
                String current = setting.currentValue() == null ? "" : String.valueOf(setting.currentValue());
                if (current.equals(value)) { done.accept(key + ": already " + value); return; }
                presence.activity("waiting", 1);
                PersonConfirmation.ask(editor, agent, "Change " + key + "?", (current.isEmpty() ? "(empty)" : current) + "  →  " + (value.isEmpty() ? "(empty)" : value),
                    (setting.description() == null ? "" : setting.description() + "\n\n") + "This setting runs programs or changes what agents may do, so " + agent + " needs your permission.",
                    "Allow Change", true, allowed -> {
                        if (!allowed) { done.accept(key + ": Error: the person did not allow this change"); return; }
                        confirmedKey = key;
                        try { done.accept(applyAgentValue(control, key, value)); } finally { confirmedKey = null; }
                    });
            });
            apply.setRepeats(false); apply.start();
        });
        step[0].start();
    }

    private String applyAgentValue(JComponent control, String key, String value) {
        if (!isDisplayable()) return key + ": Error: Settings closed";
        // Clear the status line first: changing the same setting twice in a row leaves the same text, which read as no change.
        feedback.setText(" ");
        String before = feedback.getText();
        if (control instanceof JCheckBox box) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) return key + ": Error: use true or false";
            if (box.isSelected() == Boolean.parseBoolean(value)) return key + ": already " + value.toLowerCase(java.util.Locale.ROOT);
            box.doClick();
        } else if (control instanceof JComboBox<?> combo) {
            boolean listed = false;
            for (int i = 0; i < combo.getItemCount(); i++) if (value.equals(String.valueOf(combo.getItemAt(i)))) listed = true;
            if (!listed) { var choices = new java.util.ArrayList<String>(); for (int i = 0; i < combo.getItemCount(); i++) choices.add(String.valueOf(combo.getItemAt(i))); return key + ": Error: choose one of " + String.join(", ", choices); }
            if (value.equals(String.valueOf(combo.getSelectedItem()))) return key + ": already " + value;
            combo.setSelectedItem(value);
        } else if (control instanceof JTextField field) {
            if (value.equals(field.getText())) return key + ": already " + value;
            field.requestFocusInWindow(); field.setText(value); field.postActionEvent();
        } else return key + ": Error: this setting cannot be changed here";
        String after = feedback.getText();
        if (!after.equals(before)) return after;
        // No status message: report from the control itself whether it now holds the value.
        return shows(control, value) ? key + ": set to " + value : key + ": no change";
    }

    private static boolean shows(JComponent control, String value) {
        if (control instanceof JCheckBox box) return box.isSelected() == Boolean.parseBoolean(value);
        if (control instanceof JComboBox<?> combo) return value.equals(String.valueOf(combo.getSelectedItem()));
        return control instanceof JTextField field && value.equals(field.getText());
    }

    private void resetScroll() {
        if (settingsScroll != null) settingsScroll.getViewport().setViewPosition(new java.awt.Point(0, 0));
    }

    private static JComponent settingControl(Component parent, String key) {
        if (parent instanceof JComponent component && key.equals(component.getClientProperty("shed.setting.key"))) return component;
        if (parent instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                JComponent found = settingControl(child, key);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void updateDetailWidths() {
        if (settingsScroll == null) return;
        int width = settingsScroll.getViewport().getWidth() - uiPixels(28);
        if (width <= 0 || width == laidOutDetailWidth) return;
        laidOutDetailWidth = width;
        for (Component row : settings.getComponents()) {
            if (!(row instanceof JPanel panel)) continue;
            for (Component child : panel.getComponents()) {
                if (child instanceof RowHeader header) header.fit(width);
                if (!(child instanceof JLabel detail)
                    || !Boolean.TRUE.equals(detail.getClientProperty("shed.setting.description"))) continue;
                detail.setPreferredSize(null);
                View html = (View) detail.getClientProperty(BasicHTML.propertyKey);
                if (html == null) continue;
                html.setSize(width, 0);
                int height = (int) Math.ceil(html.getPreferredSpan(View.Y_AXIS));
                detail.setPreferredSize(new Dimension(width, Math.max(height + 2,
                    detail.getFontMetrics(detail.getFont()).getHeight())));
            }
        }
        settings.revalidate();
        settings.repaint();
    }

    private JComponent createDescriptor(SettingsApplication.Setting descriptor) {
        JPanel panel = new JPanel(new BorderLayout(0, uiPixels(4)));
        panel.setOpaque(true);
        panel.setBackground(theme.surface());
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(uiPixels(12), uiPixels(12), uiPixels(12), uiPixels(12))));
        JLabel name = new JLabel(settingTitle(descriptor.key()));
        name.setToolTipText(descriptor.description());
        JComponent input = control(descriptor);
        name.setLabelFor(input);
        AccessibilitySupport.describe(input, descriptor.key(), descriptor.description() + " Current value: " + descriptor.currentValue());
        input.putClientProperty("shed.setting.key", descriptor.key());
        if (invalidKeys.contains(descriptor.key())) input.putClientProperty("shed.invalid", true);
        JButton reset = FlatWorkbenchControls.button("Reset"); reset.setName("settings.reset." + descriptor.key());
        reset.setEnabled(!descriptor.currentValue().equals(descriptor.defaultValue()) || drafts.containsKey(descriptor.key()));
        resetButtons.put(descriptor.key(), reset);
        reset.setToolTipText("Reset " + descriptor.key() + " to its default value");
        AccessibilitySupport.describe(reset, "Reset " + descriptor.key(), "Restore this setting to its default value through the normal settings operation.");
        reset.addActionListener(event -> persist(descriptor.key(), descriptor.defaultValue()));
        RowHeader top;
        if (input instanceof JCheckBox box) {
            box.setText(settingTitle(descriptor.key()));
            top = new RowHeader(box, reset);
        } else {
            JPanel controls = new JPanel(new BorderLayout(uiPixels(8), 0));
            controls.setOpaque(false);
            input.setMinimumSize(new Dimension(0, input.getMinimumSize().height));
            controls.add(input, BorderLayout.CENTER);
            controls.add(reset, BorderLayout.EAST);
            top = new RowHeader(name, controls);
        }
        panel.add(top, BorderLayout.NORTH);
        String defaultValue = descriptor.defaultValue();
        String detailText = descriptor.key() + " · " + descriptor.description() + " Default: " + defaultValue + ". " + descriptor.applyBehavior();
        JLabel detail = new JLabel("<html>" + escape(descriptor.description()) + "</html>");
        detail.setToolTipText(detailText);
        detail.putClientProperty("shed.setting.description", Boolean.TRUE);
        AccessibilitySupport.describe(detail, descriptor.key() + " description", detailText);
        detail.setVerticalAlignment(SwingConstants.TOP);
        detail.setOpaque(false);
        detail.setMinimumSize(new Dimension());
        panel.add(detail, BorderLayout.CENTER);
        return panel;
    }

    private final class RowHeader extends JPanel {
        private final JComponent label;
        private final JComponent controls;
        private boolean stacked;

        RowHeader(JComponent label, JComponent controls) {
            super(new java.awt.GridBagLayout());
            this.label = label;
            this.controls = controls;
            label.setMinimumSize(new Dimension(0, label.getMinimumSize().height));
            setOpaque(false);
            add(label);
            add(controls);
            layoutColumns();
        }

        void fit(int width) {
            boolean next = width < label.getPreferredSize().width + controls.getPreferredSize().width + uiPixels(8);
            if (next != stacked) {
                stacked = next;
                layoutColumns();
            }
        }

        private void layoutColumns() {
            var layout = (java.awt.GridBagLayout) getLayout();
            var cell = new java.awt.GridBagConstraints();
            cell.gridx = 0;
            cell.gridy = 0;
            cell.weightx = 1;
            cell.fill = java.awt.GridBagConstraints.HORIZONTAL;
            layout.setConstraints(label, cell);
            cell.gridx = stacked ? 0 : 1;
            cell.gridy = stacked ? 1 : 0;
            cell.weightx = stacked ? 1 : 0;
            cell.insets = stacked ? new Insets(uiPixels(4), 0, 0, 0) : new Insets(0, uiPixels(8), 0, 0);
            layout.setConstraints(controls, cell);
        }
    }

    private JComponent control(SettingsApplication.Setting descriptor) {
        if ("boolean".equals(descriptor.type())) {
            JCheckBox box = new JCheckBox();
            box.setSelected(Boolean.parseBoolean(descriptor.currentValue()));
            box.addActionListener(event -> persist(descriptor.key(), Boolean.toString(box.isSelected())));
            return box;
        }
        var profiles = descriptor.key().equals("terminal.default.profile") ? BuiltInTerminalProfiles.detect() : List.<BuiltInTerminalProfiles.Profile>of();
        String[] choices = descriptor.key().equals("terminal.default.profile")
            ? BuiltInTerminalProfiles.settingChoices(descriptor.currentValue(), profiles).toArray(String[]::new) : choices(descriptor.allowedValues());
        if (choices != null) {
            JComboBox<String> combo = new JComboBox<>(choices);
            combo.setPreferredSize(new Dimension(uiPixels(220), combo.getPreferredSize().height));
            combo.setEditable(false);
            combo.setRenderer((list, value, index, selected, focused) -> {
                String title=value==null?"":value;
                if(descriptor.key().equals("terminal.default.profile") && value!=null) {
                    var profile=BuiltInTerminalProfiles.resolve(value,profiles);
                    title = BuiltInTerminalProfiles.settingLabel(value, profiles);
                    if (profile != null) title += " — " + profile.command().getFirst();
                }
                if (descriptor.key().equals(DiffStyle.KEY)) {
                    var style = DiffStyle.parse(value);
                    if (style != null) title = style.label;
                }
                JLabel item = new JLabel(title);
                item.setOpaque(true);
                item.setBorder(BorderFactory.createEmptyBorder(uiPixels(2), uiPixels(7), uiPixels(2), uiPixels(7)));
                item.setBackground(selected ? theme.selection() : theme.field());
                item.setForeground(selected ? theme.selectionText() : theme.foreground());
                return item;
            });
            combo.setSelectedItem(descriptor.currentValue());
            combo.addActionListener(event -> { if (!refreshing && combo.getSelectedItem() != null) persist(descriptor.key(), String.valueOf(combo.getSelectedItem())); });
            return combo;
        }
        JTextField field = new JTextField(drafts.getOrDefault(descriptor.key(), descriptor.currentValue()), 16);
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() { drafts.put(descriptor.key(), field.getText()); }
            public void insertUpdate(DocumentEvent event) { changed(); }
            public void removeUpdate(DocumentEvent event) { changed(); }
            public void changedUpdate(DocumentEvent event) { changed(); }
        });
        final String[] savedValue = { descriptor.currentValue() };
        Runnable save = () -> {
            String value = field.getText();
            if (value.equals(savedValue[0])) return;
            if (persist(descriptor.key(), value)) savedValue[0] = value;
        };
        field.addActionListener(event -> save.run());
        field.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent event) { save.run(); }
        });
        return field;
    }

    @Override public void dispose() {
        searchRefresh.stop();
        super.dispose();
    }

    private boolean persist(String key, String value) {
        if (refreshing) return false;
        String result = editor.agentOwnsEditor() && !ConfigSettingsApplication.agentMayChange(key) && !key.equals(confirmedKey)
            ? "Error: only you can change this setting; agents cannot" : application.update(key, value);
        feedback.setText(key + ": " + result);
        feedback.getAccessibleContext().setAccessibleDescription(feedback.getText());
        if (result.startsWith("Error")) {
            invalidKeys.add(key);
            WorkbenchStyle.intent(feedback, "error");
            JComponent control = settingControl(settings, key);
            if (control != null) { control.putClientProperty("shed.invalid", true); control.repaint(); }
            if (resetButtons.get(key) != null) resetButtons.get(key).setEnabled(true);
            return false;
        }
        WorkbenchStyle.intent(feedback, result.contains("(self-healed ") ? "warning" : "success");
        drafts.remove(key);
        invalidKeys.remove(key);
        settings.invalidate(key);
        theme = DialogTheme.from(editor.configManager);
        applyTheme(this);
        SwingUtilities.invokeLater(() -> { if (isDisplayable()) refresh(); });
        return true;
    }

    private static String settingTitle(String key) {
        return switch (key) {
            case "theme" -> "Color theme";
            case "font.family" -> "Editor font";
            case "font.size" -> "Editor font size";
            case "ui.font.family" -> "Interface font";
            case "ui.font.size" -> "Interface font size";
            case "ui.zoom" -> "Interface scale";
            case "ui.reduce.motion" -> "Reduce motion";
            case "agent.terminal.attach" -> "Agents in the terminal can ask for control";
            case "ui.density" -> "Interface density";
            case "ui.outline.visible" -> "Open Outline on startup";
            case "keymap.profile" -> "Keyboard profile";
            case DiffStyle.KEY -> "Diff style";
            default -> {
                String words = key.replace('.', ' ').replace('_', ' ');
                yield words.isEmpty() ? key : Character.toUpperCase(words.charAt(0)) + words.substring(1);
            }
        };
    }

    private static String[] choices(String allowed) {
        if (allowed == null || !allowed.contains(" | ")) return null;
        String[] values = allowed.split(" \\| ");
        for (String value : values) if (value.contains(" ")) return null;
        return values;
    }

    private int uiPixels(int value) {
        return UiZoom.scale(value, editor.configManager.getUiZoom());
    }

    private void applyTheme(Component component) {
        editor.editorUiController.applyUiTheme(component);
    }

    private static String escape(String value) {
        return (value == null ? "" : value).replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\n", "<br>");
    }

}
