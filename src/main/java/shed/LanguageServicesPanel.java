package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Font;
import java.util.EnumMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

final class LanguageServicesPanel extends JPanel implements ToolWindowHost.ToolSurface {
    enum Section {
        CATALOG("Catalog"), STATUS("Server Status"), MAPPINGS("Mappings"), ERRORS("Errors"), MANAGED("Managed Status");

        final String label;
        Section(String label) { this.label = label; }
    }

    private final Texteditor editor;
    private final ManagedLanguageServicesPanel catalog;
    private final JTabbedPane tabs = new JTabbedPane();
    private final Map<Section, JPanel> pages = new EnumMap<>(Section.class);
    private final Map<Section, WorkbenchTablePanel> tables = new EnumMap<>(Section.class);
    private final CardLayout headerActionsLayout = new CardLayout();
    private final JPanel headerActions = new JPanel(headerActionsLayout);

    LanguageServicesPanel(Texteditor editor, ManagedLanguageServicesPanel catalog) {
        super(new BorderLayout(0, WorkbenchStyle.px(8)));
        this.editor = editor;
        this.catalog = catalog;
        setName("language.workspace");
        int inset = WorkbenchStyle.px(10);
        setBorder(BorderFactory.createEmptyBorder(inset, inset, 0, inset));
        var header = new JPanel(new BorderLayout(inset, 0));
        var title = new JLabel("Language Services");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 4f));
        header.add(title, BorderLayout.CENTER);
        var refresh = FlatWorkbenchControls.button("Refresh");
        refresh.addActionListener(event -> { refresh(); focus(); });
        headerActions.add(new JPanel(), "catalog");
        headerActions.add(refresh, "inspect");
        header.add(headerActions, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        tabs.setName("language.pages");
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        AccessibilitySupport.describe(tabs, "Language Services pages", "Browse the catalog, server status, mappings, errors, or managed status.");
        for (Section section : Section.values()) {
            var page = new JPanel(new BorderLayout());
            if (section == Section.CATALOG) page.add(catalog);
            else page.setBorder(BorderFactory.createEmptyBorder(inset, 0, 0, 0));
            pages.put(section, page);
            tabs.addTab(section.label, page);
        }
        tabs.addChangeListener(event -> refresh());
        add(tabs, BorderLayout.CENTER);
    }

    void select(Section section) {
        if (selectedSection() == section) refresh();
        else tabs.setSelectedComponent(pages.get(section));
    }

    ManagedLanguageServicesPanel agentCatalog() { select(Section.CATALOG); return catalog; }

    void selectService(ManagedLanguageCatalog.Entry entry) {
        select(Section.CATALOG);
        catalog.selectService(entry);
        catalog.focus();
    }

    private Section selectedSection() { return Section.values()[tabs.getSelectedIndex()]; }

    @Override public JPanel component() { return this; }

    @Override public void refresh() {
        Section section = selectedSection();
        headerActionsLayout.show(headerActions, section == Section.CATALOG ? "catalog" : "inspect");
        if (section == Section.CATALOG) {
            catalog.refresh();
            return;
        }
        WorkbenchTablePanel table = editor.lspController.languageStatusPage(section, this::selectService);
        table.enableFiltering("Filter " + section.label.toLowerCase(java.util.Locale.ROOT));
        WorkbenchTablePanel old = tables.put(section, table);
        if (old != null) table.setInitialFilter(old.filterText());
        JPanel page = pages.get(section);
        page.removeAll();
        page.add(table);
        editor.editorUiController.applyUiTheme(table);
        editor.editorUiController.applyUiFont(table);
        page.revalidate();
        page.repaint();
    }

    @Override public void focus() {
        Section section = selectedSection();
        if (section == Section.CATALOG) catalog.focus();
        else {
            WorkbenchTablePanel table = tables.get(section);
            if (table != null) table.focusFilter();
        }
    }

    @Override public void close() { catalog.close(); }
}
