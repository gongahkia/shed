package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.JTextArea;
import javax.swing.JOptionPane;

/** Existing palette preview plus explicitly requested, data-only Open VSX discovery. */
final class ThemeGalleryDialog extends JDialog {
    private static WeakReference<ThemeGalleryDialog> livePreview = new WeakReference<>(null);
    private static final List<Swatch> SWATCHES = List.of(
        new Swatch("Editor", ThemePreview::normal),
        new Swatch("Insert", ThemePreview::insert),
        new Swatch("Command", ThemePreview::command),
        new Swatch("Visual", ThemePreview::visual),
        new Swatch("Replace", ThemePreview::replace),
        new Swatch("Text", ThemePreview::foreground),
        new Swatch("Accent", ThemePreview::accent),
        new Swatch("String", ThemePreview::stringAccent)
    );

    private final Texteditor editor;
    private final DefaultListModel<Object> themeModel = new DefaultListModel<>();
    private final JList<Object> themes = new JList<>(themeModel);
    private final ThemeCodePreview codePreview = new ThemeCodePreview();
    private final ThemeSwatchGrid swatchGrid = new ThemeSwatchGrid();
    private final JLabel title = new JLabel();
    private final JLabel status = new JLabel() {
        @Override public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            if (getParent() != null && getParent().getWidth() > 0)
                size.width = Math.min(size.width, getParent().getWidth() / 2);
            return size;
        }
    };
    private final JButton applyAndSave = FlatWorkbenchControls.button("Apply Theme");
    private final JButton previewInApp = FlatWorkbenchControls.button("Preview in App");
    private final OpenVsxThemeService registry;
    private final JCheckBox showVsx = new JCheckBox("Show VSX themes");
    private final JTextField query = FlatWorkbenchControls.search("Search themes");
    private final JButton search = FlatWorkbenchControls.button("Search");
    private final JButton install = FlatWorkbenchControls.button("Install Package");
    private final JButton remove = FlatWorkbenchControls.button("Remove Package");
    private final JButton license = FlatWorkbenchControls.button("License");
    private final JComboBox<ImportedTheme> variants = new JComboBox<>();
    private final JTextArea details = new JTextArea(2, 32);
    private final Map<OpenVsxThemeService.Extension, PackagePreview> downloaded = new HashMap<>();
    private final Set<OpenVsxThemeService.Extension> unsupported = new HashSet<>();
    private List<OpenVsxThemeService.Extension> results = List.of();
    private String resultQuery;
    private String filter = "";
    private int jobId = -1;
    private int searchJobId = -1;
    private int previewJobId = -1;
    private OpenVsxThemeService.Extension pendingPreview;
    private int request;
    private boolean closed;
    private boolean rebuildingThemes;
    private ConfigManager.ThemePreviewLease previewLease;

    private record PackagePreview(OpenVsxThemeService.Download download, int variant) {
        ImportedTheme selected() { return download.themes().get(variant); }
    }

    static void showFor(Texteditor editor) {
        if (editor == null) return;
        for (Window window : editor.getOwnedWindows()) {
            if (window instanceof ThemeGalleryDialog gallery && gallery.isDisplayable()) {
                gallery.setVisible(true);
                gallery.toFront();
                return;
            }
        }
        new ThemeGalleryDialog(editor).setVisible(true);
    }

    static void cancelLivePreview() {
        ThemeGalleryDialog gallery = livePreview.get();
        if (gallery != null) gallery.cancelPreview();
    }

    private ThemeGalleryDialog(Texteditor editor) {
        this(editor, new OpenVsxThemeService());
    }

    ThemeGalleryDialog(Texteditor editor, OpenVsxThemeService registry) {
        super(editor, "Theme Gallery", false);
        this.editor = editor;
        this.registry = registry;
        setName("appearance.themes");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        add(content(), BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1080, 610);
        pack();
        setLocationRelativeTo(editor);
        loadThemes();
        runJob("Loading installed themes…", token -> editor.configManager.importedThemeStore().load(), values -> {
            editor.configManager.replaceImportedThemes(values);
            loadThemes();
        });
    }

    private JSplitPane content() {
        int padding = WorkbenchStyle.px(12);
        JPanel preview = new JPanel(new BorderLayout(0, padding));
        preview.setBorder(BorderFactory.createEmptyBorder(padding, padding, padding, padding));
        codePreview.setName("themes.preview");
        codePreview.setBorder(BorderFactory.createLineBorder(editor.configManager.getSubtleBorderColor()));
        swatchGrid.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()));
        variants.setVisible(false);
        variants.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof ImportedTheme theme ? theme.name() : value, index, selected, focus);
            }
        });
        variants.addActionListener(event -> selectDownloadedVariant());
        AccessibilitySupport.describe(variants, "Package theme variant", "Choose a downloaded palette to inspect before installing.");
        JPanel previewHeader = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        title.setFont(editor.resolveUiFont().deriveFont(Font.BOLD, (float) WorkbenchStyle.px(18)));
        previewHeader.add(title, BorderLayout.NORTH);
        previewHeader.add(variants, BorderLayout.SOUTH);
        preview.add(previewHeader, BorderLayout.NORTH);
        preview.add(codePreview, BorderLayout.CENTER);
        JPanel lower = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        lower.add(swatchGrid, BorderLayout.NORTH);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        AccessibilitySupport.describe(details, "Theme source and compatibility", "Publisher, license, repository and color translation limitations.");
        JScrollPane themeDetails = new JScrollPane(details);
        themeDetails.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()));
        lower.add(themeDetails, BorderLayout.CENTER);
        preview.add(lower, BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sources(), preview);
        split.setResizeWeight(0.28);
        split.setDividerLocation(WorkbenchStyle.px(270));
        return split;
    }

    private JPanel actions() {
        previewInApp.addActionListener(event -> {
            if (previewLease == null) previewSelectedTheme();
            else cancelPreview();
        });
        previewInApp.setToolTipText("Temporarily preview in this workbench without saving. Close or cancel to restore.");
        applyAndSave.addActionListener(event -> applySelectedTheme());
        applyAndSave.setToolTipText("Use this theme now and save it to ~/.shed/config.toml.");
        JButton close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        JPanel panel = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING,
            WorkbenchStyle.px(6), WorkbenchStyle.px(4))));
        install.addActionListener(event -> installPackage());
        remove.addActionListener(event -> removePackage());
        license.addActionListener(event -> showLicense());
        panel.add(remove);
        panel.add(license);
        panel.add(install);
        panel.add(close);
        panel.add(previewInApp);
        panel.add(applyAndSave);
        JPanel footer = new JPanel(new BorderLayout(WorkbenchStyle.px(8), 0));
        footer.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(WorkbenchStyle.px(4), WorkbenchStyle.px(12),
                WorkbenchStyle.px(4), WorkbenchStyle.px(8))));
        status.putClientProperty("shed.muted", true);
        status.addPropertyChangeListener("text", event -> status.setToolTipText(status.getText().strip()));
        footer.add(status, BorderLayout.WEST);
        footer.add(panel, BorderLayout.CENTER);
        return footer;
    }

    private void loadThemes() {
        selectInstalledTheme(editor.configManager.getThemeId());
        themes.ensureIndexIsVisible(themes.getSelectedIndex());
        themes.requestFocusInWindow();
        if (!editor.configManager.importedThemeFailure().isEmpty()) status.setText(editor.configManager.importedThemeFailure());
    }

    private void selectInstalledTheme(String id) {
        ThemePreview target = editor.configManager.getThemePreviews().stream().filter(theme -> theme.id().equals(id)).findFirst().orElse(null);
        rebuildThemes(target);
    }

    private ThemePreview selectedTheme() {
        return themes.getSelectedValue() instanceof ThemePreview theme ? theme : null;
    }

    private OpenVsxThemeService.Extension selectedPackage() {
        return themes.getSelectedValue() instanceof OpenVsxThemeService.Extension extension ? extension : null;
    }

    private void rebuildThemes(Object preferred) {
        Object previous = themes.getSelectedValue();
        var installed = editor.configManager.getThemePreviews().stream()
            .filter(theme -> (theme.displayName() + " " + theme.id()).toLowerCase(Locale.ROOT).contains(filter)).toList();
        rebuildingThemes = true;
        try {
            themeModel.clear();
            if (showVsx.isSelected()) themeModel.addAll(results.stream().filter(theme -> !unsupported.contains(theme)).toList());
            themeModel.addAll(installed);
            if (preferred != null && themeModel.contains(preferred)) themes.setSelectedValue(preferred, false);
            else if (!installed.isEmpty()) {
                String active = editor.configManager.getThemeId();
                themes.setSelectedValue(installed.stream().filter(theme -> theme.id().equals(active)).findFirst().orElse(installed.getFirst()), false);
            }
        } finally {
            rebuildingThemes = false;
        }
        if (!Objects.equals(previous, themes.getSelectedValue()) || previous == null) updateSelection();
    }

    private void updateSelection() {
        var selected = selectedPackage();
        if (!Objects.equals(pendingPreview, selected)) cancelPreviewDownload();
        if (selected != null) {
            cancelPreview();
            showDiscovery(selected);
            loadSelectedPreview();
            return;
        }
        ThemePreview preview = selectedTheme();
        if (preview == null) {
            cancelPreview();
            title.setText("Select a theme");
            status.setText(" ");
            codePreview.setTheme(null);
            swatchGrid.setTheme(null);
            details.setText("");
            variants.setVisible(false);
            previewInApp.setVisible(false);
            applyAndSave.setVisible(false);
            install.setVisible(false);
            license.setVisible(false);
            remove.setVisible(false);
            return;
        }
        boolean active = preview.id().equals(editor.configManager.getThemeId());
        title.setText(preview.displayName());
        status.setText(active ? "Current theme" : " ");
        previewInApp.setVisible(true);
        applyAndSave.setVisible(true);
        applyAndSave.setEnabled(true);
        ImportedTheme imported = editor.configManager.importedTheme(preview.id());
        codePreview.setTheme(preview, imported);
        swatchGrid.setTheme(preview);
        variants.setVisible(false);
        variants.setModel(new DefaultComboBoxModel<>());
        install.setVisible(false);
        remove.setVisible(imported != null);
        remove.setEnabled(jobId < 0 && imported != null && !packageInUse(imported.packageId()));
        remove.setToolTipText("Remove this package after applying and saving a different theme.");
        license.setVisible(imported != null);
        details.setText(imported == null ? "Built-in theme" : description(imported));
        details.setCaretPosition(0);
        previewInApp.setEnabled(true);
        if (previewLease != null) previewSelectedTheme();
    }

    void previewSelectedTheme() {
        ThemePreview selected = selectedTheme();
        if (selected == null) return;
        // Swing UI defaults are process-wide; independent multi-window previews need separate qualification.
        for (Window window : Window.getWindows()) {
            if (window instanceof Texteditor && window != editor && window.isDisplayable()) {
                status.setText("Workbench preview requires one Shed window; palette preview remains available.");
                return;
            }
        }
        String before = editor.configManager.getThemeId();
        if (previewLease == null) previewLease = editor.configManager.previewTheme(selected.id());
        else previewLease.select(selected.id());
        if (previewLease == null) return;
        livePreview = new WeakReference<>(this);
        previewInApp.setText("Cancel Preview");
        remove.setEnabled(false);
        status.setText("Previewing " + selected.displayName() + " — not saved");
        if (!before.equals(editor.configManager.getThemeId())) editor.applyThemeColors();
        themes.repaint();
    }

    void cancelPreview() {
        if (previewLease == null) return;
        String before = editor.configManager.getThemeId();
        previewLease.close();
        previewLease = null;
        if (livePreview.get() == this) livePreview.clear();
        previewInApp.setText("Preview in App");
        if (editor.isDisplayable() && !before.equals(editor.configManager.getThemeId())) editor.applyThemeColors();
        if (selectedTheme() != null) updateSelection();
    }

    @Override public void dispose() {
        closed = true;
        request++;
        if (jobId >= 0) editor.asyncJobService.cancel(jobId);
        cancelRegistrySearch();
        cancelPreviewDownload();
        jobId = -1;
        downloaded.clear();
        variants.removeAllItems();
        cancelPreview();
        super.dispose();
    }

    private JPanel sources() {
        themes.setName("themes.list");
        themes.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        themes.setCellRenderer(new ThemeCellRenderer());
        themes.setToolTipText("");
        themes.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !rebuildingThemes) updateSelection();
        });
        themes.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                int index = themes.locationToIndex(event.getPoint());
                if (!javax.swing.SwingUtilities.isLeftMouseButton(event) || index < 0
                    || index != themes.getSelectedIndex() || !themes.getCellBounds(index, index).contains(event.getPoint())) return;
                if (selectedPackage() != null) loadSelectedPreview();
                else if (event.getClickCount() == 2) applySelectedTheme();
            }
        });
        themes.getInputMap().put(javax.swing.KeyStroke.getKeyStroke("ENTER"), "open-theme");
        themes.getActionMap().put("open-theme", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                if (selectedPackage() != null) loadSelectedPreview(); else applySelectedTheme();
            }
        });
        AccessibilitySupport.describe(themes, "Themes", "Choose an installed theme or load a preview of an Open VSX package.");
        showVsx.setName("themes.showVsx");
        showVsx.addActionListener(event -> applyFilter(false));
        query.addActionListener(event -> applyFilter(true));
        search.addActionListener(event -> applyFilter(true));

        int padding = WorkbenchStyle.px(8);
        JPanel header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        header.setBorder(BorderFactory.createEmptyBorder(padding, padding, padding, padding));
        header.add(showVsx, BorderLayout.NORTH);
        JPanel searchBar = new JPanel(new BorderLayout(WorkbenchStyle.px(6), 0));
        searchBar.add(query, BorderLayout.CENTER);
        searchBar.add(search, BorderLayout.EAST);
        header.add(searchBar, BorderLayout.CENTER);
        JScrollPane scroll = new JScrollPane(themes, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        JPanel catalog = new JPanel(new BorderLayout());
        catalog.add(header, BorderLayout.NORTH);
        catalog.add(scroll, BorderLayout.CENTER);
        catalog.setMinimumSize(new Dimension());
        catalog.setPreferredSize(editor.editorUiController.scaleUiDimension(270, 500));
        return catalog;
    }

    private void applyFilter(boolean searchRequested) {
        Object selected = themes.getSelectedValue();
        String text = query.getText().strip();
        filter = text.toLowerCase(Locale.ROOT);
        cancelRegistrySearch();
        boolean fetch = showVsx.isSelected() && (searchRequested || !text.equals(resultQuery));
        if (fetch && !text.equals(resultQuery)) {
            results = List.of();
            resultQuery = null;
        }
        rebuildThemes(selected);
        if (fetch) searchRegistry(text);
        else if (showVsx.isSelected() && !results.isEmpty()) themes.ensureIndexIsVisible(0);
        else {
            themes.ensureIndexIsVisible(themes.getSelectedIndex());
            if (!showVsx.isSelected()) updateSelection();
        }
        refreshSearchControls();
    }

    private void searchRegistry(String text) {
        status.setText("Checking Open VSX themes…");
        searchJobId = editor.asyncJobService.submit("Search Open VSX themes", token -> registry.search(text, token), (job, entries, error) -> {
            if (closed || searchJobId != job.getId()) return;
            searchJobId = -1;
            refreshSearchControls();
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || entries == null) {
                status.setText(error instanceof IOException ? error.getMessage() : "Open VSX search unavailable.");
                return;
            }
            Object selected = themes.getSelectedValue();
            boolean reused = text.equals(resultQuery);
            resultQuery = text;
            results = entries;
            downloaded.keySet().retainAll(entries);
            rebuildThemes(selected);
            if (!reused && selectedPackage() == null && !entries.isEmpty()) themes.ensureIndexIsVisible(0);
            var packageSelection = selectedPackage();
            if (packageSelection == null) {
                long count = entries.stream().filter(theme -> !unsupported.contains(theme)).count();
                status.setText(count == 0 ? "No compatible Open VSX themes found." : count + " Open VSX packages available");
            } else if (downloaded.containsKey(packageSelection)) showDiscovery(packageSelection);
            if (pendingPreview != null) status.setText("Loading theme previews…");
        });
    }

    private void cancelRegistrySearch() {
        if (searchJobId >= 0) editor.asyncJobService.cancel(searchJobId);
        searchJobId = -1;
    }

    private void refreshSearchControls() {
        search.setEnabled(jobId < 0 && searchJobId < 0);
        query.setEnabled(jobId < 0);
        install.setEnabled(jobId < 0 && searchJobId < 0 && downloaded.containsKey(selectedPackage()));
    }

    private void loadSelectedPreview() {
        var selected = selectedPackage();
        if (selected == null || closed || jobId >= 0 || selected.equals(pendingPreview) || downloaded.containsKey(selected)) return;
        cancelPreviewDownload();
        pendingPreview = selected;
        status.setText("Loading theme previews…");
        previewJobId = editor.asyncJobService.submit("Preview Open VSX theme", token -> registry.download(selected, token), (job, value, error) -> {
            if (closed || previewJobId != job.getId()) return;
            previewJobId = -1;
            pendingPreview = null;
            if (!selected.equals(selectedPackage())) return;
            if (job.getStatus() == AsyncJobService.Status.SUCCEEDED && value != null) {
                downloaded.put(selected, new PackagePreview(value, 0));
                showDiscovery(selected);
                themes.repaint();
            } else if (error instanceof OpenVsxThemeService.UnsupportedThemeException) {
                unsupported.add(selected);
                rebuildThemes(null);
                status.setText(selected.displayName() + " hidden. " + error.getMessage());
            } else {
                status.setText("Preview unavailable. " + (error instanceof IOException ? error.getMessage() : "Select the package to retry."));
            }
        });
    }

    private void cancelPreviewDownload() {
        if (previewJobId >= 0) editor.asyncJobService.cancel(previewJobId);
        previewJobId = -1;
        pendingPreview = null;
    }

    private void showDiscovery(OpenVsxThemeService.Extension selected) {
        PackagePreview preview = downloaded.get(selected);
        boolean loaded = preview != null;
        previewInApp.setVisible(false);
        applyAndSave.setVisible(false);
        install.setVisible(loaded);
        refreshSearchControls();
        install.setText(loaded && editor.configManager.importedTheme(preview.selected().id()) != null ? "Update Package" : "Install Package");
        remove.setVisible(false);
        license.setVisible(loaded);
        variants.setVisible(loaded);
        title.setText(selected.displayName());
        if (loaded) {
            var model = new DefaultComboBoxModel<>(preview.download().themes().toArray(ImportedTheme[]::new));
            model.setSelectedItem(preview.selected());
            variants.setModel(model);
            showDownloadedTheme(preview.selected());
            status.setText(preview.download().themes().size() + " theme variants available to install");
        } else {
            variants.setModel(new DefaultComboBoxModel<>());
            codePreview.setTheme(null);
            swatchGrid.setTheme(null);
            details.setText(selected.id() + " · " + selected.version() + "\n" + selected.description());
            details.setCaretPosition(0);
        }
    }

    private void selectDownloadedVariant() {
        var selected = selectedPackage();
        PackagePreview preview = downloaded.get(selected);
        int variant = variants.getSelectedIndex();
        if (preview == null || variant < 0 || variant == preview.variant()) return;
        var next = new PackagePreview(preview.download(), variant);
        downloaded.put(selected, next);
        showDownloadedTheme(next.selected());
        themes.repaint();
    }

    private void showDownloadedTheme(ImportedTheme theme) {
        codePreview.setTheme(theme.preview(), theme);
        swatchGrid.setTheme(theme.preview());
        details.setText(description(theme));
        details.setCaretPosition(0);
    }

    private static String description(ImportedTheme theme) {
        return theme.packageId() + " · " + theme.version() + " · License: " + theme.license() + "\n"
            + theme.repository() + "\n" + String.join("\n", theme.limitations());
    }

    private boolean packageInUse(String id) {
        if (editor.configManager.usesImportedPackage(id)) return true;
        for (Window window : Window.getWindows()) {
            if (window instanceof Texteditor other && other.isDisplayable() && other.configManager.usesImportedPackage(id)) return true;
        }
        return false;
    }

    private boolean canManage(String id) {
        for (Window window : Window.getWindows()) if (window instanceof Texteditor && window != editor && window.isDisplayable()) {
            status.setText("Install or remove themes with one Shed window open.");
            return false;
        }
        if (packageInUse(id)) {
            status.setText("Apply and save a different theme before updating or removing this package.");
            return false;
        }
        return true;
    }

    private void installPackage() {
        PackagePreview preview = downloaded.get(selectedPackage());
        if (preview == null || searchJobId >= 0) return;
        List<ImportedTheme> batch = preview.download().themes();
        String id = batch.getFirst().packageId();
        if (!canManage(id)) return;
        ImportedTheme selected = preview.selected();
        runJob("Installing theme palettes…", token -> {
            OpenVsxThemeService.checkCancelled(token);
            return editor.configManager.importedThemeStore().install(batch);
        }, values -> {
            editor.configManager.replaceImportedThemes(values);
            selectInstalledTheme(selected.id());
            ThemePreview current = selectedTheme();
            if (current == null || !current.id().equals(selected.id())) {
                filter = "";
                query.setText("");
                resultQuery = null;
                results = List.of();
                selectInstalledTheme(selected.id());
                if (showVsx.isSelected()) searchRegistry("");
            }
            themes.ensureIndexIsVisible(themes.getSelectedIndex());
            status.setText("Installed " + id + " · preview or apply a theme · available offline");
        });
    }

    private void removePackage() {
        ThemePreview selected = selectedTheme();
        ImportedTheme imported = selected == null ? null : editor.configManager.importedTheme(selected.id());
        if (imported == null || !canManage(imported.packageId())) return;
        if (JOptionPane.showConfirmDialog(this, "Remove all installed palettes from " + imported.packageId() + "?",
            "Remove Theme Package", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        runJob("Removing theme package…", token -> {
            OpenVsxThemeService.checkCancelled(token);
            return editor.configManager.importedThemeStore().remove(imported.packageId());
        }, values -> {
            editor.configManager.replaceImportedThemes(values);
            loadThemes();
            status.setText("Theme package removed");
        });
    }

    private void showLicense() {
        PackagePreview preview = downloaded.get(selectedPackage());
        ThemePreview installed = selectedTheme();
        ImportedTheme theme = preview != null ? preview.selected()
            : installed == null ? null : editor.configManager.importedTheme(installed.id());
        if (theme == null) return;
        JTextArea text = new JTextArea(theme.license() + "\n\n" + (theme.licenseText().isEmpty()
            ? "No conventional LICENSE file supplied. Review the package repository: " + theme.repository() : theme.licenseText()), 20, 65);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new JScrollPane(text), "Theme License", JOptionPane.PLAIN_MESSAGE);
    }

    private <T> void runJob(String message, AsyncJobService.JobTask<T> task, java.util.function.Consumer<T> accept) {
        if (closed || jobId >= 0) return;
        int expected = ++request;
        status.setText(message);
        search.setEnabled(false);
        install.setEnabled(false);
        remove.setEnabled(false);
        query.setEnabled(false);
        showVsx.setEnabled(false);
        themes.setEnabled(false);
        previewInApp.setEnabled(false);
        applyAndSave.setEnabled(false);
        jobId = editor.asyncJobService.submit("Theme Gallery", task, (job, value, error) -> {
            if (closed || expected != request) return;
            jobId = -1;
            showVsx.setEnabled(true);
            themes.setEnabled(true);
            refreshSearchControls();
            updateSelection();
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || value == null) {
                status.setText("Theme operation failed. " + (error instanceof IOException ? error.getMessage() : "Try again or use an installed theme."));
            } else accept.accept(value);
        });
    }

    private void applySelectedTheme() {
        if (jobId >= 0) return;
        ThemePreview preview = selectedTheme();
        if (preview == null) return;
        ConfigManager.ThemePreviewLease lease = previewLease;
        if (lease == null) lease = editor.configManager.previewTheme(preview.id());
        if (lease == null) {
            status.setText("Theme preview is no longer available");
            return;
        }
        try {
            int count = lease.acceptAndPersist();
            previewLease = null;
            if (livePreview.get() == this) livePreview.clear();
            previewInApp.setText("Preview in App");
            editor.applyThemeColors();
            remove.setEnabled(false);
            status.setText("Theme set to " + preview.id() + "    Saved config (" + count + " keys)");
        } catch (IOException error) {
            if (previewLease == null) lease.close();
            status.setText("Error saving config: " + error.getMessage());
            return;
        }
        title.setText(preview.displayName());
        applyAndSave.setEnabled(true);
        themes.repaint();
        codePreview.repaint();
        swatchGrid.repaint();
    }

    private static String hex(Color color) {
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }

    private static Color readable(Color background) {
        double luminance = (0.2126 * background.getRed() + 0.7152 * background.getGreen() + 0.0722 * background.getBlue()) / 255.0;
        return luminance > 0.55 ? Color.BLACK : Color.WHITE;
    }

    private record Swatch(String label, java.util.function.Function<ThemePreview, Color> color) { }

    private final class ThemeCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focused);
            ThemePreview palette = null;
            if (value instanceof ThemePreview preview) {
                String active = preview.id().equals(editor.configManager.getThemeId()) ? "  · Current" : "";
                label.setText(preview.displayName() + active);
                label.setToolTipText(preview.id());
                palette = preview;
            } else if (value instanceof OpenVsxThemeService.Extension extension) {
                label.setText(extension.displayName() + "  · VSX");
                PackagePreview preview = downloaded.get(extension);
                label.setToolTipText(preview == null ? extension.id() : preview.selected().displayName());
                if (preview != null) palette = preview.selected().preview();
            }
            label.setIcon(palette == null ? null : new PaletteIcon(palette));
            label.setIconTextGap(9);
            label.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
            return label;
        }
    }

    private static final class PaletteIcon implements javax.swing.Icon {
        private final ThemePreview theme;

        private PaletteIcon(ThemePreview theme) { this.theme = theme; }
        @Override public int getIconWidth() { return 56; }
        @Override public int getIconHeight() { return 17; }
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            for (int index = 0; index < SWATCHES.size(); index++) {
                int left = index * getIconWidth() / SWATCHES.size();
                int right = (index + 1) * getIconWidth() / SWATCHES.size();
                graphics.setColor(SWATCHES.get(index).color().apply(theme));
                graphics.fillRect(x + left, y, right - left, getIconHeight());
            }
            graphics.setColor(component.getForeground());
            graphics.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
        }
    }

    private static final class ThemeCodePreview extends JPanel {
        private ThemePreview theme;
        private ImportedTheme imported;

        private ThemeCodePreview() { setPreferredSize(new Dimension(610, 360)); }
        private void setTheme(ThemePreview theme) { setTheme(theme, null); }
        private void setTheme(ThemePreview theme, ImportedTheme imported) { this.theme = theme; this.imported = imported; repaint(); }
        private Color syntax(String role, Color fallback) {
            return imported != null && imported.colors().containsKey(role) ? imported.color(role) : fallback;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (theme == null) return;
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                var insets = getInsets();
                int width = Math.max(0, getWidth() - insets.left - insets.right);
                int height = Math.max(0, getHeight() - insets.top - insets.bottom);
                g.translate(insets.left, insets.top);
                g.clipRect(0, 0, width, height);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(theme.normal());
                g.fillRect(0, 0, width, height);
                int gutter = Math.min(WorkbenchStyle.px(62), Math.max(WorkbenchStyle.px(46), width / 11));
                g.setColor(syntax("ui.linenumber.background", theme.command()));
                g.fillRect(0, 0, gutter, height);
                Font font = new Font(Font.MONOSPACED, Font.PLAIN, getFont().getSize());
                g.setFont(font);
                FontMetrics metrics = g.getFontMetrics();
                int line = metrics.getHeight() + WorkbenchStyle.px(7);
                int firstBaseline = WorkbenchStyle.px(8) + metrics.getAscent();
                Color keyword = syntax("ui.syntax.keyword", theme.accent()), string = syntax("ui.syntax.string", theme.stringAccent());
                drawLine(g, metrics, gutter, firstBaseline, "1", "public ", keyword, "class ", imported == null ? theme.stringAccent() : keyword, "ThemePreview {", theme.foreground());
                drawLine(g, metrics, gutter, firstBaseline + line, "2", "    ", theme.foreground(), "String ", syntax("ui.syntax.type", theme.stringAccent()), "name = ", theme.foreground(), "\"" + theme.displayName() + "\";", string);
                g.setColor(syntax("ui.selection", theme.visual()));
                g.fillRect(gutter, firstBaseline + line * 2 - metrics.getAscent(), width - gutter, line);
                drawLine(g, metrics, gutter, firstBaseline + line * 2, "3", "    ", theme.foreground(), "int ", imported == null ? theme.stringAccent() : keyword, "themes = ", theme.foreground(), "32", syntax("ui.syntax.number", theme.accent()), ";", theme.foreground());
                drawLine(g, metrics, gutter, firstBaseline + line * 3, "4", "    ", theme.foreground(), "// selected theme preview", syntax("ui.syntax.comment", blend(theme.foreground(), theme.normal(), 0.48)));
                drawLine(g, metrics, gutter, firstBaseline + line * 4, "5", "}", theme.foreground());
                int footerHeight = Math.max(WorkbenchStyle.px(30), line);
                g.setColor(theme.insert());
                g.fillRect(gutter, height - footerHeight, width - gutter, footerHeight);
                g.setColor(readable(theme.insert()));
                g.drawString("INSERT   ·   Ln 3, Col 5", gutter + WorkbenchStyle.px(12),
                    height - footerHeight + (footerHeight - metrics.getHeight()) / 2 + metrics.getAscent());
            } finally {
                g.dispose();
            }
        }

        private void drawLine(Graphics2D g, FontMetrics metrics, int gutter, int baseline, String number, Object... segments) {
            g.setColor(syntax("ui.linenumber.foreground", blend(theme.foreground(), theme.normal(), 0.45)));
            int numberWidth = metrics.stringWidth(number);
            g.drawString(number, gutter - numberWidth - WorkbenchStyle.px(10), baseline);
            int x = gutter + WorkbenchStyle.px(12);
            for (int index = 0; index < segments.length; index += 2) {
                String text = (String) segments[index];
                g.setColor((Color) segments[index + 1]);
                g.drawString(text, x, baseline);
                x += metrics.stringWidth(text);
            }
        }

        private static Color blend(Color first, Color second, double ratio) {
            double amount = Math.max(0.0, Math.min(1.0, ratio));
            return new Color((int) Math.round(first.getRed() * (1.0 - amount) + second.getRed() * amount),
                (int) Math.round(first.getGreen() * (1.0 - amount) + second.getGreen() * amount),
                (int) Math.round(first.getBlue() * (1.0 - amount) + second.getBlue() * amount));
        }
    }

    private static final class ThemeSwatchGrid extends JPanel {
        private ThemePreview theme;

        private void setTheme(ThemePreview theme) { this.theme = theme; repaint(); }

        @Override public Dimension getPreferredSize() {
            var insets = getInsets();
            int textHeight = getFontMetrics(getFont().deriveFont(Font.BOLD)).getHeight()
                + getFontMetrics(getFont().deriveFont(Font.PLAIN)).getHeight();
            int rowsHeight = 2 * (textHeight + WorkbenchStyle.px(14));
            return new Dimension(WorkbenchStyle.px(560), rowsHeight + insets.top + insets.bottom);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (theme == null) return;
            int columns = 4;
            int rows = 2;
            var insets = getInsets();
            int contentWidth = Math.max(0, getWidth() - insets.left - insets.right);
            int contentHeight = Math.max(0, getHeight() - insets.top - insets.bottom);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.translate(insets.left, insets.top);
                g.clipRect(0, 0, contentWidth, contentHeight);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Font headingFont = getFont().deriveFont(Font.BOLD);
                Font valueFont = getFont().deriveFont(Font.PLAIN);
                FontMetrics headingMetrics = g.getFontMetrics(headingFont);
                FontMetrics valueMetrics = g.getFontMetrics(valueFont);
                int padding = WorkbenchStyle.px(6);
                int chip = WorkbenchStyle.px(18);
                for (int index = 0; index < SWATCHES.size(); index++) {
                    int column = index % columns, row = index / columns;
                    int x = column * contentWidth / columns, y = row * contentHeight / rows;
                    int width = (column + 1) * contentWidth / columns - x;
                    int height = (row + 1) * contentHeight / rows - y;
                    Color color = SWATCHES.get(index).color().apply(theme);
                    Graphics2D tile = (Graphics2D) g.create(x, y, width, height);
                    try {
                        tile.setColor(color);
                        tile.fillRoundRect(padding, padding, chip, chip, padding, padding);
                        tile.setColor(javax.swing.UIManager.getColor("shed.border"));
                        tile.drawRoundRect(padding, padding, chip, chip, padding, padding);
                        int textX = padding * 2 + chip;
                        tile.setColor(getForeground());
                        tile.setFont(headingFont);
                        tile.drawString(SWATCHES.get(index).label(), textX, padding + headingMetrics.getAscent());
                        tile.setColor(javax.swing.UIManager.getColor("shed.muted"));
                        tile.setFont(valueFont);
                        tile.drawString(hex(color), textX, padding + headingMetrics.getHeight() + valueMetrics.getAscent());
                    } finally {
                        tile.dispose();
                    }
                }
            } finally {
                g.dispose();
            }
        }

    }
}
