package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;
import javax.swing.*;

/** Persistent search controls and source locations; results never replace the source document. */
final class WorkspaceSearchPanel implements ToolWindowHost.ToolSurface {
    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final JTextField query = FlatWorkbenchControls.search("Find in files");
    private final JTextField include = FlatWorkbenchControls.textField("**/*.{java,kt}");
    private final JTextField exclude = FlatWorkbenchControls.textField("build/**");
    private final JCheckBox matchCase = new JCheckBox("Match case", true);
    private final JCheckBox regex = new JCheckBox("Regex");
    private final JCheckBox wholeWord = new JCheckBox("Whole word");
    private final DefaultListModel<WorkspaceTextSearchService.Match> model = new DefaultListModel<>();
    private final JList<WorkspaceTextSearchService.Match> results = new JList<>(model);
    private final JScrollPane resultScroll = new JScrollPane(results, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
        JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    private final JLabel status = new JLabel();
    private final JPanel body = new JPanel(new BorderLayout(0, 6));
    private final JPanel findResults = new JPanel(new BorderLayout(0, 6));
    private final JPanel submit = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
    private final JButton cancel = button("Cancel", this::cancel);
    private final JButton replaceToggle = button("Replace…", this::toggleReplace);
    private final JPanel filters = new JPanel(new GridLayout(1, 2, 8, 4));
    private final JButton filterToggle = button("Filters", this::toggleFilters);
    private final Timer debounce = new Timer(300, event -> search());
    private boolean replaceMode;
    private boolean searchPending;
    private boolean changing;
    private boolean initialized;
    private List<WorkspaceTextSearchService.Match> displayed = List.of();

    WorkspaceSearchPanel(Texteditor editor) {
        this.editor = editor;
        panel.setName("workspaceSearch");
        query.setName("workspaceSearch.query");
        include.setName("workspaceSearch.include");
        exclude.setName("workspaceSearch.exclude");
        results.setName("workspaceSearch.results");
        WorkbenchStyle.emptyText(results, "Search your workspace to see matching lines");
        debounce.setRepeats(false);
        JPanel controls = new JPanel(new BorderLayout(6, 4)) {
            @Override public Dimension getMinimumSize() {
                return new Dimension(super.getMinimumSize().width, getPreferredSize().height);
            }
        };
        var queryLayout = new BorderLayout(6, 4);
        JPanel queryRow = new JPanel(queryLayout);
        queryRow.add(query, BorderLayout.CENTER);
        submit.add(button("Search", this::search));
        submit.add(cancel);
        queryRow.add(submit, BorderLayout.EAST);

        JPanel actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, 6, 3)));
        for (JCheckBox option : List.of(matchCase, regex, wholeWord)) {
            actions.add(option); option.addActionListener(event -> edited());
        }
        actions.add(button("Current File", () -> {
            try {
                var pattern = request().pattern();
                editor.toolWindowHost.dismissSearchPopup();
                editor.inlineFindBar.showFind(pattern);
            }
            catch (IllegalArgumentException error) { WorkbenchStyle.message(status, error.getMessage(), "error"); }
        }));
        actions.add(replaceToggle);
        actions.add(filterToggle);
        controls.add(queryRow, BorderLayout.NORTH);
        controls.add(actions, BorderLayout.CENTER);
        var filtersLayout = (GridLayout) filters.getLayout();
        var includes = field("Include", include);
        var excludes = field("Exclude", exclude);
        filters.add(includes);
        filters.add(excludes);
        filters.setVisible(false);
        filterToggle.getAccessibleContext().setAccessibleDescription("Show or hide the include and exclude file filters");
        controls.add(filters, BorderLayout.SOUTH);
        controls.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) {
                actions.revalidate();
                int queryWidth = query.getPreferredSize().width + submit.getPreferredSize().width + queryLayout.getHgap();
                String submitPosition = controls.getWidth() < queryWidth ? BorderLayout.SOUTH : BorderLayout.EAST;
                if (!submitPosition.equals(queryLayout.getConstraints(submit))) {
                    queryRow.add(submit, submitPosition);
                    queryRow.revalidate();
                }
                int combined = includes.getPreferredSize().width + excludes.getPreferredSize().width + filtersLayout.getHgap();
                int rows = controls.getWidth() < combined ? 2 : 1;
                if (filtersLayout.getRows() != rows) {
                    filtersLayout.setRows(rows);
                    filters.revalidate();
                }
            }
        });
        panel.add(controls, BorderLayout.NORTH);
        findResults.add(resultScroll, BorderLayout.CENTER);
        findResults.add(status, BorderLayout.SOUTH);
        body.add(findResults);
        panel.add(body, BorderLayout.CENTER);
        status.putClientProperty("shed.muted", true);
        status.putClientProperty("html.disable", true);
        status.addPropertyChangeListener("text", event -> status.setToolTipText(status.getText()));
        results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        results.setToolTipText("");
        results.setCellRenderer(new ResultRow());
        for (JTextField field : List.of(query, include, exclude)) {
            field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent event) { edited(); }
                public void removeUpdate(javax.swing.event.DocumentEvent event) { edited(); }
                public void changedUpdate(javax.swing.event.DocumentEvent event) { edited(); }
            });
            field.addActionListener(event -> {
                if (replaceMode) editor.toolWindowHost.replacePanel().preview();
                else search();
            });
        }
        query.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "results");
        query.getActionMap().put("results", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (!replaceMode && !model.isEmpty()) { if (results.getSelectedIndex() < 0) results.setSelectedIndex(0); results.requestFocusInWindow(); }
            }
        });
        results.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open");
        results.getActionMap().put("open", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent event) { openSelected(); }
        });
        results.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                int row = results.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2
                    && row >= 0 && results.getCellBounds(row, row).contains(event.getPoint())) openSelected();
            }
        });
        AccessibilitySupport.describe(query, "Workspace search", "Find text in all workspace folders. Enter starts a search; Down focuses results.");
        AccessibilitySupport.describe(include, "Included files", "Comma-separated globs, such as **/*.{java,kt}. Empty includes all visible files.");
        AccessibilitySupport.describe(exclude, "Excluded files", "Comma-separated globs, such as build/**. Ignore rules also apply.");
        AccessibilitySupport.describe(results, "Workspace search results", "Enter or double-click opens the selected file at its matching location.");
        AccessibilitySupport.describe(status, "Search progress", "Progress, cancellation, errors and result limits.");
        refreshAppearance();
    }
    private static JLabel label(String text, JComponent field) { JLabel label = new JLabel(text); label.setLabelFor(field); return label; }
    private static JPanel field(String name, JTextField field) { JPanel row = new JPanel(new BorderLayout(5, 0)); row.add(label(name, field), BorderLayout.WEST); row.add(field); return row; }
    private static JButton button(String title, Runnable action) { JButton button = FlatWorkbenchControls.button(title); button.addActionListener(event -> action.run()); return button; }
    private WorkspaceSearchCoordinator coordinator() { return editor.paletteController.workspaceSearch(); }
    // Agent search (AgentFindActions) types into the same fields and sets the same options a person does.
    JTextField agentQuery() { return query; }
    JTextField agentInclude() { return include; }
    JTextField agentExclude() { return exclude; }
    JList<WorkspaceTextSearchService.Match> agentResults() { return results; }
    void agentOptions(boolean caseSensitive, boolean regularExpression, boolean word) {
        changing = true;
        matchCase.setSelected(caseSensitive); regex.setSelected(regularExpression); wholeWord.setSelected(word);
        changing = false;
    }
    void agentShowFilters() { if (!filters.isVisible()) toggleFilters(); }
    void agentSearch() { if (replaceMode) toggleReplace(); search(); }
    WorkspaceSearchQuery request() { return new WorkspaceSearchQuery(pattern(), include.getText(), exclude.getText()); }
    boolean hasQuery() { return !query.getText().isEmpty(); }
    private SearchPattern pattern() { return new SearchPattern(query.getText(), matchCase.isSelected(), regex.isSelected(), wholeWord.isSelected()); }
    private boolean matchesPattern(SearchPattern value) {
        return query.getText().equals(value.query()) && matchCase.isSelected() == value.caseSensitive()
            && regex.isSelected() == value.regex() && wholeWord.isSelected() == value.wholeWord();
    }
    private void toggleReplace() {
        editor.showToolWindow(replaceMode ? ToolWindowHost.Tab.SEARCH : ToolWindowHost.Tab.REPLACE);
    }
    private void toggleFilters() {
        filters.setVisible(!filters.isVisible());
        panel.revalidate();
        panel.repaint();
    }
    private void updateFilterToggle() {
        int count = (include.getText().isBlank() ? 0 : 1) + (exclude.getText().isBlank() ? 0 : 1);
        filterToggle.setText(count == 0 ? "Filters" : "Filters (" + count + ")");
    }

    boolean isReplaceMode() { return replaceMode; }

    void showReplacement(JPanel replacement) {
        boolean expanded = replacement != null;
        if (replaceMode == expanded) return;
        replaceMode = expanded;
        replaceToggle.setText(expanded ? "Hide Replace" : "Replace…");
        submit.setVisible(!expanded);
        body.removeAll();
        body.add(expanded ? replacement : findResults);
        panel.revalidate();
        panel.repaint();
        if (expanded) debounce.stop();
        else if (searchPending) debounce.restart();
    }

    void focusQuery(SearchPattern initial) {
        boolean updated = initial != null && !matchesPattern(initial);
        changing = true;
        if (updated) { query.setText(initial.query()); matchCase.setSelected(initial.caseSensitive()); regex.setSelected(initial.regex()); wholeWord.setSelected(initial.wholeWord()); }
        changing = false;
        if (updated) editor.toolWindowHost.invalidateReplacementPreview();
        query.selectAll(); SwingUtilities.invokeLater(query::requestFocusInWindow);
    }
    private void edited() {
        if (changing) return;
        updateFilterToggle();
        debounce.stop(); coordinator().invalidate();
        editor.toolWindowHost.invalidateReplacementPreview();
        searchPending = !query.getText().isEmpty();
        if (!replaceMode && searchPending) { debounce.restart(); cancel.setEnabled(true); }
    }
    void cancel() { searchPending = false; debounce.stop(); coordinator().cancel(); }
    private void search() {
        searchPending = false;
        debounce.stop();
        if (editor.closingDown || !editor.isDisplayable()) return;
        try { coordinator().search(request()); }
        catch (IllegalArgumentException error) { coordinator().invalidate(); WorkbenchStyle.message(status, "Invalid search: " + error.getMessage(), "error"); }
    }
    private void openSelected() {
        WorkspaceTextSearchService.Match selected = results.getSelectedValue();
        if (selected != null) {
            editor.toolWindowHost.dismissSearchPopup();
            editor.openFileAtAsync(new java.io.File(selected.filePath()), selected.line(), selected.column(), "search");
        }
    }
    @Override public void refreshAppearance() {
        panel.setBorder(BorderFactory.createEmptyBorder(px(8), px(10), px(6), px(10)));
        SearchControlMetrics.apply(panel, editor);
        results.setFont(editor.resolveUiFont());
        var metrics = results.getFontMetrics(results.getFont());
        results.setFixedCellHeight(Math.max(px(42), metrics.getHeight() * 2 + px(8)));
        var insets = resultScroll.getInsets();
        resultScroll.setMinimumSize(new Dimension(0, results.getFixedCellHeight() + insets.top + insets.bottom));
    }

    private int px(int value) { return UiZoom.scale(value, editor.configManager.getUiZoom()); }

    private final class ResultRow extends JPanel implements ListCellRenderer<WorkspaceTextSearchService.Match> {
        private final JLabel file = new JLabel();
        private final JLabel location = new JLabel();
        private final JLabel preview = new JLabel();

        ResultRow() {
            super(new BorderLayout());
            var header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            header.add(file, BorderLayout.CENTER);
            header.add(location, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);
            add(preview, BorderLayout.CENTER);
            file.putClientProperty("html.disable", true);
            preview.putClientProperty("html.disable", true);
        }

        @Override public Component getListCellRendererComponent(JList<? extends WorkspaceTextSearchService.Match> owner,
                WorkspaceTextSearchService.Match match, int index, boolean selected, boolean focused) {
            var background = selected ? owner.getSelectionBackground() : owner.getBackground();
            var foreground = selected ? owner.getSelectionForeground() : owner.getForeground();
            var secondary = selected ? foreground
                : AccessibilitySupport.readableText(editor.configManager.getMutedForegroundColor(), background);
            setBackground(background);
            setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, px(2), 0, 0, focused ? editor.configManager.getFocusColor() : background),
                BorderFactory.createEmptyBorder(px(4), px(8), px(4), px(10))));
            var path = Path.of(match.filePath());
            file.setText(path.getFileName().toString());
            file.setFont(owner.getFont().deriveFont(Font.BOLD));
            file.setForeground(foreground);
            location.setText(match.line() + ":" + match.column());
            location.setFont(owner.getFont());
            location.setForeground(secondary);
            location.setBorder(BorderFactory.createEmptyBorder(0, px(8), 0, 0));
            preview.setText(match.preview());
            preview.setFont(owner.getFont());
            preview.setForeground(secondary);
            setToolTipText("File: " + match.filePath());
            getAccessibleContext().setAccessibleName(match.filePath() + ", line " + match.line() + ", " + match.preview());
            return this;
        }
    }
    void setQuery(WorkspaceSearchQuery value) {
        boolean updated = !matchesPattern(value.pattern()) || !include.getText().equals(value.include())
            || !exclude.getText().equals(value.exclude());
        changing = true;
        try {
            if (!query.getText().equals(value.pattern().query())) query.setText(value.pattern().query());
            matchCase.setSelected(value.pattern().caseSensitive());
            regex.setSelected(value.pattern().regex()); wholeWord.setSelected(value.pattern().wholeWord());
            if (!include.getText().equals(value.include())) include.setText(value.include());
            if (!exclude.getText().equals(value.exclude())) exclude.setText(value.exclude());
        } finally { changing = false; }
        updateFilterToggle();
        if (updated) editor.toolWindowHost.invalidateReplacementPreview();
    }
    @Override public JPanel component() { return panel; }
    @Override public void focus() { query.requestFocusInWindow(); }
    @Override public void close() { debounce.stop(); }
    @Override public void refresh() {
        WorkspaceSearchCoordinator.Snapshot snapshot = coordinator().snapshot();
        if (!initialized && snapshot.query() != null) {
            changing = true;
            query.setText(snapshot.query().pattern().query());
            matchCase.setSelected(snapshot.query().pattern().caseSensitive());
            regex.setSelected(snapshot.query().pattern().regex()); wholeWord.setSelected(snapshot.query().pattern().wholeWord());
            include.setText(snapshot.query().include()); exclude.setText(snapshot.query().exclude());
            changing = false;
        }
        initialized = true;
        updateFilterToggle();
        cancel.setEnabled(snapshot.running());
        WorkbenchStyle.message(status, snapshot.status(), snapshot.status().startsWith("Search failed") ? "error" : null);
        WorkbenchStyle.emptyText(results, snapshot.running() ? "Searching workspace files…" : snapshot.query() == null
            ? "Enter text to search this workspace" : "No matches · change the query or file filters");
        if (!displayed.equals(snapshot.matches())) {
            WorkspaceTextSearchService.Match selection = results.getSelectedValue();
            displayed = snapshot.matches(); model.clear(); model.addAll(displayed);
            if (selection != null && displayed.contains(selection)) results.setSelectedValue(selection, false);
        }
    }
}
