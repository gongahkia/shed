package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

final class MasonLanguageBrowser extends JPanel {
    private final AsyncJobService jobs;
    private final DefaultListModel<MasonLanguageRegistry.Server> matches = new DefaultListModel<>();
    private final JList<MasonLanguageRegistry.Server> servers = new JList<>(matches);
    private final JTextField search = FlatWorkbenchControls.search("Search Mason by language or server");
    private final JTextArea details = new JTextArea();
    private final JLabel status = new JLabel();
    private final JButton refresh = FlatWorkbenchControls.button("Refresh");
    private final JButton catalog = FlatWorkbenchControls.button("Open in Shed Catalog");
    private final JButton registry = FlatWorkbenchControls.button("View on Mason");
    private List<MasonLanguageRegistry.Server> entries = List.of();
    private int job = -1;

    MasonLanguageBrowser(AsyncJobService jobs, Consumer<ManagedLanguageCatalog.Entry> showCatalog, Runnable back) {
        super(new BorderLayout(8, 8));
        this.jobs = jobs;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        setName("language.mason");
        var header = new JPanel(new BorderLayout(6, 0));
        header.add(search, BorderLayout.CENTER);
        header.add(refresh, BorderLayout.EAST);
        refresh.addActionListener(event -> load());
        add(header, BorderLayout.NORTH);
        servers.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        var results = new JScrollPane(servers, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, results, new JScrollPane(details));
        split.setResizeWeight(.48);
        add(split, BorderLayout.CENTER);
        servers.addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) describeSelection(); });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filter(); }
            @Override public void removeUpdate(DocumentEvent event) { filter(); }
            @Override public void changedUpdate(DocumentEvent event) { filter(); }
        });
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEADING));
        var backButton = FlatWorkbenchControls.button("Back to Language Services");
        backButton.addActionListener(event -> back.run());
        buttons.add(backButton);
        catalog.addActionListener(event -> {
            var selected = servers.getSelectedValue();
            if (selected == null) return;
            var match = MasonLanguageRegistry.catalogEntry(selected);
            if (match != null) showCatalog.accept(match);
        });
        buttons.add(catalog);
        registry.addActionListener(event -> openRegistry());
        buttons.add(registry);
        var footer = new JPanel(new BorderLayout(0, 4));
        status.putClientProperty("html.disable", true);
        footer.add(status, BorderLayout.NORTH);
        footer.add(buttons, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
        describeSelection();
    }

    void open() {
        if (entries.isEmpty() && job < 0) load();
        search.requestFocusInWindow();
    }

    void close() {
        if (job >= 0) jobs.cancel(job);
    }

    private void load() {
        if (job >= 0) return;
        refresh.setEnabled(false);
        status.setText("Loading Mason Registry…");
        job = jobs.submit("Load Mason language servers", token -> new MasonLanguageRegistry().load(token),
            (snapshot, result, error) -> {
                job = -1;
                refresh.setEnabled(true);
                if (error == null && result != null) {
                    entries = result;
                    filter();
                } else {
                    status.setText("Could not load Mason Registry. Select Refresh to retry.");
                    status.setToolTipText(error == null ? null : error.getMessage());
                }
            });
    }

    private void filter() {
        var selected = servers.getSelectedValue();
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        matches.clear();
        matches.addAll(entries.stream().filter(server -> {
            String text = (server + " " + server.description()).toLowerCase(Locale.ROOT);
            return java.util.Arrays.stream(words).allMatch(text::contains);
        }).toList());
        if (selected != null) servers.setSelectedValue(selected, true);
        if (servers.isSelectionEmpty() && !matches.isEmpty()) servers.setSelectedIndex(0);
        SwingUtilities.invokeLater(() -> servers.ensureIndexIsVisible(servers.getSelectedIndex()));
        status.setToolTipText(null);
        int count = matches.size();
        status.setText(job >= 0 ? "Loading Mason Registry…" : count + (count == 1 ? " language server" : " language servers"));
        describeSelection();
    }

    private void describeSelection() {
        var server = servers.getSelectedValue();
        var match = server == null ? null : MasonLanguageRegistry.catalogEntry(server);
        catalog.setVisible(match != null);
        registry.setEnabled(server != null);
        details.setText(server == null ? "" : server + "\n\n" + server.description() + "\n\n"
            + (match == null ? "See Mason for upstream setup." : "Open the Shed catalog entry for setup and available installation options."));
        details.setCaretPosition(0);
    }

    private void openRegistry() {
        var selected = servers.getSelectedValue();
        if (selected == null) return;
        try {
            AgentQuestions.openBrowser(URI.create("https://mason-registry.dev/registry/list#" + selected.name()));
        } catch (Exception error) {
            status.setText("Could not open the Mason package page.");
        }
    }
}
