package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Image;
import java.util.HashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/** Explicit local detection and consent-gated language-service installation. */
final class ManagedLanguageServicesPanel extends JPanel implements ToolWindowHost.ToolSurface {
    interface Host {
        AsyncJobService jobs();
        String activeExtension();
        String summary();
        String command(ManagedLanguageCatalog.Entry entry);
        String arguments(ManagedLanguageCatalog.Entry entry);
        void configure(ManagedLanguageCatalog.Entry entry, String command, String arguments) throws Exception;
        void restart(ManagedLanguageCatalog.Entry entry);
        default void logs() { }
        /** Asks before installing or removing; a host without a confirmation prompt never approves. */
        default boolean confirm(java.awt.Component parent, String title, String subject, String message, String action) {
            return false;
        }
    }
    private final Host host;
    private final JLabel liveStatus = new JLabel();
    private final JTextField command = FlatWorkbenchControls.textField(null);
    private final JTextField arguments = FlatWorkbenchControls.textField(null);
    private String lastExtension;
    private final javax.swing.Timer refreshTimer = new javax.swing.Timer(1000, event -> { if(isShowing())refresh(); });
    private boolean closed;
    private final ManagedLanguageSupportService service;
    private final JList<ManagedLanguageCatalog.Entry> services = new JList<>();
    private final JTextArea details = new JTextArea();
    private final JLabel status = new JLabel("Select a language service.");
    private final JButton detect = FlatWorkbenchControls.button("Detect Local");
    private final JButton install = FlatWorkbenchControls.button("Install / Update");
    private final JButton remove = FlatWorkbenchControls.button("Remove Managed");
    private final JButton cancel = FlatWorkbenchControls.button("Cancel");
    private final JButton configure = FlatWorkbenchControls.button("Configure…");
    private final Map<ManagedLanguageCatalog.Entry, String> feedback = new HashMap<>();
    private final JPanel cards = new JPanel(new CardLayout());
    private MasonLanguageBrowser browser;
    private JPanel configuration;
    private int activeJobId = -1;
    private JButton saveButton;

    ManagedLanguageServicesPanel(Host host, ManagedLanguageSupportService service, ManagedLanguageCatalog.Entry selected) {
        super(new BorderLayout(8, 8));
        this.host = host;
        this.service = service;
        // installation and executable configuration remain human controls, as in the owned dialog
        for (JComponent control : new JComponent[]{detect,install,remove,command,arguments}) {
            control.putClientProperty("shed.agent.disabled",true);
        }
        setName("language.services");
        var local = new JPanel(new BorderLayout(8, 8));
        liveStatus.setName("language.status");liveStatus.putClientProperty("html.disable",true);
        var top = new JPanel(new BorderLayout());top.setBorder(BorderFactory.createEmptyBorder(8,8,0,8));
        top.add(liveStatus,BorderLayout.CENTER);
        var browse = FlatWorkbenchControls.button("Browse Mason…");
        browse.addActionListener(event -> showMason());
        top.add(browse, BorderLayout.EAST);
        local.add(top,BorderLayout.NORTH);
        local.add(content(), BorderLayout.CENTER);
        local.add(actions(), BorderLayout.SOUTH);
        cards.add(local, "catalog");
        add(cards, BorderLayout.CENTER);
        services.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        services.setModel(new javax.swing.DefaultListModel<>());
        javax.swing.DefaultListModel<ManagedLanguageCatalog.Entry> model = (javax.swing.DefaultListModel<ManagedLanguageCatalog.Entry>) services.getModel();
        Map<String, ImageIcon> icons = new HashMap<>();
        for (ManagedLanguageCatalog.Entry entry : ManagedLanguageCatalog.entries()) {
            model.addElement(entry);
            var resource = getClass().getResource("/assets/languages/" + entry.languageId() + ".png");
            if (resource != null) {
                Image image = new ImageIcon(resource).getImage();
                int size = WorkbenchStyle.px(20);
                icons.put(entry.languageId(), new ImageIcon(image.getScaledInstance(size, size, Image.SCALE_SMOOTH)));
            }
        }
        services.setCellRenderer(new DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof ManagedLanguageCatalog.Entry entry) {
                    setText(languageName(entry));
                    setIcon(icons.get(entry.languageId()));
                    setIconTextGap(WorkbenchStyle.px(8));
                }
                return this;
            }
        });
        services.setName("language.catalog");
        services.addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) { loadConfiguration(); refreshDetails(); } });
        detect.addActionListener(event -> detect());
        install.addActionListener(event -> install());
        remove.addActionListener(event -> remove());
        cancel.addActionListener(event -> cancel());
        if (selected != null) services.setSelectedValue(selected, true);
        if (services.getSelectedIndex() < 0 && !model.isEmpty()) services.setSelectedIndex(0);
        refresh();
    }

    @Override public JPanel component() { return this; }
    @Override public void focus() {
        if (browser != null && browser.isVisible()) browser.open();
        else services.requestFocusInWindow();
    }

    void selectService(ManagedLanguageCatalog.Entry entry) {
        showCatalog();
        services.setSelectedValue(entry, true);
    }

    private void showMason() {
        if (browser == null) {
            browser = new MasonLanguageBrowser(host.jobs(), this::selectService, this::showCatalog);
            cards.add(browser, "mason");
            var owner = javax.swing.SwingUtilities.getWindowAncestor(this);
            if (owner instanceof javax.swing.JDialog dialog && dialog.getOwner() instanceof Texteditor editor) {
                editor.editorUiController.applyUiTheme(browser);
                editor.editorUiController.applyUiFont(browser);
            }
        }
        ((CardLayout) cards.getLayout()).show(cards, "mason");
        browser.open();
    }

    private void showCatalog() {
        ((CardLayout) cards.getLayout()).show(cards, "catalog");
        services.requestFocusInWindow();
    }

    @Override public void refresh() {
        String summary = host.summary();
        liveStatus.setText(summary);
        liveStatus.setToolTipText(summary);
        String extension = host.activeExtension();
        if (!java.util.Objects.equals(lastExtension, extension)) {
            lastExtension = extension;
            ManagedLanguageCatalog.Entry entry = service.entryFor(extension);
            if (entry != null) services.setSelectedValue(entry, true);
        }
    }
    @Override public void addNotify() { super.addNotify(); refresh(); refreshTimer.start(); }
    @Override public void removeNotify() { refreshTimer.stop(); super.removeNotify(); }
    @Override public void close() { closed=true;refreshTimer.stop(); cancel(); if (browser != null) browser.close(); }

    private void loadConfiguration() {
        if(selected()==null)return;
        command.setText(host.command(selected()));arguments.setText(host.arguments(selected()));
    }

    private JPanel content() {
        JScrollPane list = new JScrollPane(services);
        list.setBorder(BorderFactory.createTitledBorder("Languages"));
        details.setEditable(false);
        details.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        JScrollPane detailScroll = new JScrollPane(details);
        detailScroll.setBorder(BorderFactory.createTitledBorder("Server"));
        detailScroll.setMinimumSize(new Dimension(0, WorkbenchStyle.px(120)));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, detailScroll);
        split.setResizeWeight(0.30);
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        panel.add(split, BorderLayout.CENTER);
        configuration = new JPanel(new BorderLayout(4, 4));
        configuration.setBorder(BorderFactory.createTitledBorder("Server configuration"));
        var fields = new JPanel(new java.awt.GridLayout(2, 2, 8, 4));
        command.setName("language.command");arguments.setName("language.arguments");
        var executableLabel = new JLabel("Executable");
        executableLabel.setLabelFor(command);
        fields.add(executableLabel);fields.add(command);
        var argumentsLabel = new JLabel("Arguments");
        argumentsLabel.setLabelFor(arguments);
        fields.add(argumentsLabel);fields.add(arguments);
        var save = FlatWorkbenchControls.button("Save and Start");save.setName("language.configure");saveButton = save;
        save.putClientProperty("shed.agent.disabled",true);
        save.addActionListener(event -> {
            if(selected()==null||activeJobId>=0)return;
            try {
                if(command.getText().isBlank())throw new IllegalArgumentException("Choose a server executable.");
                if(!arguments.getText().isBlank())ShellCommand.directCommand(arguments.getText());
                host.configure(selected(),command.getText().trim(),arguments.getText().trim());
                setFeedback(selected(), "Configuration saved. Starting the server for open files.");
                refresh();
            } catch(Exception error){setFeedback(selected(), error.getMessage());}
        });
        var restart = FlatWorkbenchControls.button("Restart Server");
        restart.setName("language.restart");
        restart.addActionListener(event -> {if(selected()!=null&&activeJobId<0){host.restart(selected());refresh();}});
        var logs = FlatWorkbenchControls.button("Logs");
        logs.addActionListener(event -> host.logs());
        var advanced = new JPanel(new FlowLayout(FlowLayout.LEADING));
        advanced.add(save);
        advanced.add(restart);
        advanced.add(logs);
        advanced.add(remove);
        configuration.add(fields, BorderLayout.CENTER);
        configuration.add(advanced, BorderLayout.SOUTH);
        configuration.setVisible(false);
        panel.add(configuration,BorderLayout.SOUTH);
        return panel;
    }

    private JPanel actions() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
        panel.add(status, BorderLayout.NORTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING));
        buttons.add(detect);
        buttons.add(install);
        configure.addActionListener(event -> {
            boolean show = !configuration.isVisible();
            configuration.setVisible(show);
            configure.setText(show ? "Hide Configuration" : "Configure…");
        });
        buttons.add(configure);
        cancel.setVisible(false);
        buttons.add(cancel);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private void refreshDetails() {
        ManagedLanguageCatalog.Entry entry = selected();
        if (entry == null) {
            details.setText("");
            install.setEnabled(false);
            return;
        }
        ManagedLanguageDistributionCatalog.Distribution distribution = service.distributionFor(entry);
        var metadata = entry.installMetadata();
        String requirement = metadata.runtimeName() + switch (metadata.runtimeRequirementKind()) {
            case MINIMUM_VERSION -> " " + metadata.minimumRuntimeVersion() + "+";
            case LATEST_STABLE -> " (latest stable)";
            case NONE -> "";
        };
        details.setText(entry.displayName() + "\n\nFiles: " + String.join(", ", entry.extensions().stream().sorted().toList())
            + "\nRequires: " + requirement + "\n\n" + (distribution == null
                ? "Use Detect Local to find an existing server, or Configure to set its executable."
                : "Use Detect Local to find an existing server, or Install / Update to review a managed install."));
        details.setCaretPosition(0);
        install.setEnabled(distribution != null && activeJobId < 0);
        install.setVisible(distribution != null);
        detect.setEnabled(activeJobId < 0);
        remove.setEnabled(activeJobId < 0);
        status.setText(feedback.getOrDefault(entry, ""));
    }

    static String languageName(ManagedLanguageCatalog.Entry entry) {
        return switch (entry.languageId()) {
            case "java" -> "Java";
            case "python" -> "Python";
            case "typescript-javascript" -> "TypeScript / JavaScript";
            case "go" -> "Go";
            case "rust" -> "Rust";
            case "c-cpp" -> "C / C++";
            case "json" -> "JSON";
            case "html" -> "HTML";
            case "css" -> "CSS";
            case "markdown" -> "Markdown";
            case "kotlin" -> "Kotlin";
            case "csharp" -> "C#";
            case "php" -> "PHP";
            case "ruby" -> "Ruby";
            case "swift" -> "Swift";
            default -> entry.displayName();
        };
    }

    private void setFeedback(ManagedLanguageCatalog.Entry entry, String message) {
        feedback.put(entry, message == null ? "" : message);
        if (entry.equals(selected())) status.setText(feedback.get(entry));
    }

    private void detect() {
        ManagedLanguageCatalog.Entry entry = selected();
        if (entry == null || activeJobId >= 0) return;
        setBusy("Detecting " + entry.displayName() + " locally...");
        activeJobId = host.jobs().submit("LSP detection: " + entry.displayName(), token -> service.detect(entry),
            (snapshot, result, error) -> {
                if(closed)return;
                activeJobId = -1;
                setFeedback(entry, error == null && result != null ? result.status().detail() : failure(error, snapshot));
                setIdle();
            });
    }

    private void install() {
        ManagedLanguageCatalog.Entry entry = selected();
        ManagedLanguageDistributionCatalog.Distribution distribution = service.distributionFor(entry);
        if (entry == null || distribution == null || activeJobId >= 0) return;
        String review = installReview(entry, distribution);
        if (!host.confirm(this, "Install " + entry.displayName() + "?", entry.displayName(), review, "Install")) return;
        ManagedLanguageInstallApproval approval = ManagedLanguageInstallApproval.approvedInLanguageServicesPanel(entry);
        setBusy("Installing " + entry.displayName() + "...");
        activeJobId = host.jobs().submit("Install " + entry.displayName(), token -> service.install(entry, approval, token),
            (snapshot, result, error) -> {
                if(closed)return;
                activeJobId = -1;
                if (error != null || result == null || !result.installed()) {
                    setFeedback(entry, error == null ? result == null ? "Install failed" : result.detail() : failure(error, snapshot));
                    setIdle();
                    return;
                }
                try {
                    configureManagedLsp(entry, result);
                    if (entry.equals(selected())) loadConfiguration();
                    setFeedback(entry, result.detail() + "; configured and restarted " + extensionList(entry) + " LSP");
                } catch (Exception configurationError) {
                    setFeedback(entry, result.detail() + "; could not save configuration: " + configurationError.getMessage());
                }
                setIdle();
            });
    }

    private void remove() {
        ManagedLanguageCatalog.Entry entry = selected();
        if (entry == null || activeJobId >= 0) return;
        if (!host.confirm(this, "Remove " + entry.displayName() + "?", entry.displayName(),
            "Removes only the files Shed installed for this language service. Your own installs and settings stay.", "Remove")) return;
        setFeedback(entry, service.remove(entry).detail());
        refreshDetails();
    }

    private void cancel() {
        if (activeJobId >= 0) host.jobs().cancel(activeJobId);
    }

    private void setBusy(String message) {
        setFeedback(selected(), message);
        detect.setEnabled(false);
        install.setEnabled(false);
        remove.setEnabled(false);
        cancel.setVisible(true);
    }

    private void setIdle() {
        cancel.setVisible(false);
        refreshDetails();refresh();
    }

    private ManagedLanguageCatalog.Entry selected() { return services.getSelectedValue(); }

    // For AgentAdminActions: the same list, buttons and fields a person uses. Install and Remove ask the person in a
    // window agents cannot reach; a new executable is confirmed by the person before Save and Start is pressed.
    JList<ManagedLanguageCatalog.Entry> agentList() { return services; }
    ManagedLanguageCatalog.Entry agentSelect(String language) {
        String wanted = language.toLowerCase(java.util.Locale.ROOT).replaceFirst("^\\.", "");
        for (int i = 0; i < services.getModel().getSize(); i++) {
            var entry = services.getModel().getElementAt(i);
            if (entry.languageId().equalsIgnoreCase(wanted) || entry.extensions().contains(wanted) || languageName(entry).equalsIgnoreCase(language)) { showCatalog(); services.setSelectedIndex(i); services.ensureIndexIsVisible(i); return entry; }
        }
        return null;
    }
    java.util.List<String> agentEntries() {
        var rows = new java.util.ArrayList<String>();
        for (int i = 0; i < services.getModel().getSize(); i++) {
            var entry = services.getModel().getElementAt(i);
            rows.add(entry.languageId() + " (" + languageName(entry) + "; " + extensionList(entry) + ")" + (service.distributionFor(entry) == null ? "" : " · installable") + (host.command(entry).isBlank() ? "" : " · runs " + host.command(entry)));
        }
        return rows;
    }
    boolean agentInstallable(ManagedLanguageCatalog.Entry entry) { return service.distributionFor(entry) != null; }
    JButton agentButton(String name) {
        return switch (name) { case "detect" -> detect; case "install" -> install; case "remove" -> remove; case "configure" -> configure; default -> saveButton; };
    }
    JTextField agentCommand() { return command; }
    JTextField agentArguments() { return arguments; }
    boolean agentConfigurationShown() { return configuration.isVisible(); }
    boolean agentBusy() { return activeJobId >= 0; }
    String agentStatus() { return status.getText(); }

    private static String primaryExtension(ManagedLanguageCatalog.Entry entry) {
        return entry.extensions().stream().sorted().findFirst().orElse(entry.languageId());
    }

    private String installReview(ManagedLanguageCatalog.Entry entry, ManagedLanguageDistributionCatalog.Distribution distribution) {
        StringBuilder review = new StringBuilder();
        if (distribution.usesPinnedArchive()) {
            review.append("Source:\n").append(distribution.artifact().source()).append("\n\nSHA-256:\n")
                .append(distribution.artifact().sha256()).append("\n\n");
        } else {
            review.append("Installer: npm\nPackages:\n");
            for (String npmPackage : distribution.npmPackages()) review.append("  ").append(npmPackage).append("\n");
            review.append("\nSource: https://registry.npmjs.org\n")
                .append("Install location: ~/.shed/managed-languages only (not global npm)\n")
                .append("npm lifecycle scripts, audit, funding, and update notifications are disabled.\n\n");
        }
        return review.append("License: ").append(entry.installMetadata().licenseName()).append("\n\n")
            .append(distribution.verificationNotice()).append("\n\n")
            .append("Install downloads once, installs, and configures the language server.\n")
            .append("Nothing is installed or updated unless you choose Install.").toString();
    }

    private void configureManagedLsp(ManagedLanguageCatalog.Entry entry, ManagedLanguageSupportService.InstallResult result) throws Exception {
        host.configure(entry,result.command().toString(),result.arguments().isEmpty() ? "" : ShellCommand.posixQuotedCommand(result.arguments()));
    }

    private static String extensionList(ManagedLanguageCatalog.Entry entry) {
        return entry.extensions().stream().sorted().map(extension -> "." + extension).collect(java.util.stream.Collectors.joining(", "));
    }

    private static String failure(Exception error, AsyncJobService.JobSnapshot snapshot) {
        if (error != null && error.getMessage() != null) return error.getMessage();
        return snapshot == null ? "Operation failed" : snapshot.getErrorMessage();
    }
}
