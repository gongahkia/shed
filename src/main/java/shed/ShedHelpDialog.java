package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Searchable, local help window shared by F1, the Help menu, and :help. */
final class ShedHelpDialog extends JDialog {
    private record Topic(String id, String title, String group, String summary) { }

    private static final List<Topic> TOPICS = List.of(
        new Topic("start", "Getting started", "START HERE", "Open a file, edit, save, and find your way around."),
        new Topic("plain", "Plain editing", "EDITING", "Native text editing and everyday shortcuts."),
        new Topic("keymap", "Keymap profiles", "EDITING", "Choose Plain, Vim, or Emacs and inspect bindings."),
        new Topic("emacs", "Emacs editing", "EDITING", "Navigation, editing, and Ctrl-X chords."),
        new Topic("textobjects", "Text objects", "VIM EDITING", "Select words, paragraphs, quotes, and brackets."),
        new Topic("surround", "Surround", "VIM EDITING", "Add, change, and remove delimiters."),
        new Topic("registers", "Registers", "VIM EDITING", "Named and special yank registers."),
        new Topic("macros", "Macros", "VIM EDITING", "Record and replay editing actions."),
        new Topic("tree", "File explorer", "NAVIGATION", "Browse and manage files in the side tree."),
        new Topic("symbols", "Symbols", "NAVIGATION", "Jump to a class, function, or heading."),
        new Topic("windows", "Split windows", "NAVIGATION", "Create splits and move focus between them."),
        new Topic("lsp", "Language services", "CODE TOOLS", "Completion, definitions, diagnostics, and formatting."),
        new Topic("tasks", "Tasks", "CODE TOOLS", "Run project tasks and inspect quickfix results."),
        new Topic("git", "Git", "CODE TOOLS", "Inspect and change repository state."),
        new Topic("session", "Sessions and workspaces", "WORKSPACE", "Restore files and manage workspace indexes."),
        new Topic("settings", "Settings", "WORKSPACE", "Configure Shed and open the typed settings reference."),
        new Topic("settings-reference", "Settings reference", "WORKSPACE", "Every setting, default, and allowed value."),
        new Topic("perf", "Performance diagnostics", "WORKSPACE", "Read local timings and benchmark the workspace index."),
        new Topic("remote", "Remote workspaces", "INTEGRATIONS", "Connect through explicit local mirror actions."),
        new Topic("container", "Dev Containers", "INTEGRATIONS", "Build, connect, and run container actions."),
        new Topic("docker", "Docker", "INTEGRATIONS", "Inspect and control local containers."),
        new Topic("compose", "Docker Compose", "INTEGRATIONS", "Run services with the installed Compose tool."),
        new Topic("database", "PostgreSQL", "INTEGRATIONS", "Run explicit database commands."),
        new Topic("update", "Updates", "INTEGRATIONS", "Manage consent for signed update checks."),
        new Topic("keybind", "Custom keybindings", "REFERENCE", "Configure Vim key mappings."),
        new Topic("commands", "Command aliases", "REFERENCE", "Define aliases for built-in commands."),
        new Topic("reference", "All commands", "REFERENCE", "Browse the complete command and motion reference.")
    );

    private final Texteditor editor;
    private final DefaultListModel<Topic> topicModel = new DefaultListModel<>();
    private final JList<Topic> topicList = new JList<>(topicModel) {
        @Override public void setFixedCellHeight(int height) {
            // Reserve extra space only for rows that start a topic group.
            super.setFixedCellHeight(-1);
        }
    };
    private final JTextField search = FlatWorkbenchControls.search("Search help");
    private final JEditorPane article = new JEditorPane();
    private final JScrollPane articleScroll = new JScrollPane(article);
    private final JLabel resultCount = new JLabel();
    private List<String> matchingCommands = List.of();
    private Topic selected;
    private String renderedAppearance;
    private boolean updatingTopics;

    static void showFor(Texteditor editor, String topic) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showFor(editor, topic));
            return;
        }
        for (Window window : editor.getOwnedWindows()) {
            if (window instanceof ShedHelpDialog dialog && dialog.isDisplayable()) {
                dialog.openTopic(topic);
                dialog.setVisible(true);
                dialog.toFront();
                return;
            }
        }
        ShedHelpDialog dialog = new ShedHelpDialog(editor);
        dialog.openTopic(topic);
        dialog.setVisible(true);
    }

    private ShedHelpDialog(Texteditor editor) {
        super(editor, "Shed Help", false);
        this.editor = editor;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        JSplitPane body = body();
        add(body, BorderLayout.CENTER);
        add(footer(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1000, 680);
        pack();
        body.setDividerLocation(Math.min(px(236), Math.max(px(138), getContentPane().getWidth() / 4)));
        setLocationRelativeTo(editor);
        addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override public void windowGainedFocus(java.awt.event.WindowEvent event) {
                if (!appearanceKey().equals(renderedAppearance)) render();
            }
        });
        installSearchShortcut();
    }

    private JPanel sidebar() {
        var sidebar = new JPanel(new BorderLayout(0, px(8)));
        sidebar.setBorder(BorderFactory.createEmptyBorder(px(12), px(12), px(8), px(8)));
        sidebar.setMinimumSize(new Dimension(px(138), 0));
        search.setName("help.search");
        search.setToolTipText("Search help topics and documented commands (Ctrl/Cmd+F)");
        AccessibilitySupport.describe(search, "Search help", "Filter help topics and documented commands.");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchChanged(); }
            @Override public void removeUpdate(DocumentEvent event) { searchChanged(); }
            @Override public void changedUpdate(DocumentEvent event) { searchChanged(); }
        });
        sidebar.add(search, BorderLayout.NORTH);

        topicList.setName("help.topics");
        topicList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        topicList.setCellRenderer(new TopicRenderer());
        topicList.setToolTipText("");
        topicList.addListSelectionListener(event -> {
            if (!updatingTopics && !event.getValueIsAdjusting() && topicList.getSelectedValue() != null)
                select(topicList.getSelectedValue());
        });
        AccessibilitySupport.describe(topicList, "Help topics", "Choose a topic to read its guide and commands.");
        var navigation = new JScrollPane(topicList, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        navigation.setBorder(BorderFactory.createEmptyBorder());
        sidebar.add(navigation, BorderLayout.CENTER);
        resultCount.putClientProperty("shed.muted", true);
        resultCount.setVisible(false);
        sidebar.add(resultCount, BorderLayout.SOUTH);
        return sidebar;
    }

    private JSplitPane body() {
        article.setName("help.article");
        article.setContentType("text/html");
        article.setEditable(false);
        article.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        article.addHyperlinkListener(event -> {
            if (event.getEventType() != javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) return;
            String target = event.getDescription();
            if (target != null && target.startsWith("shed:")) {
                openTopic(target.substring(5));
            }
        });
        AccessibilitySupport.describe(article, "Help article", "The selected Shed help topic. Links open other help topics.");
        articleScroll.setBorder(BorderFactory.createEmptyBorder());
        articleScroll.setMinimumSize(new Dimension(0, 0));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar(), articleScroll);
        split.setResizeWeight(0.24);
        return split;
    }

    private JPanel footer() {
        JPanel panel = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                graphics.setColor(editor.configManager.getSubtleBorderColor());
                graphics.drawLine(0, 0, getWidth() - 1, 0);
            }
        };
        panel.setBorder(BorderFactory.createEmptyBorder(1, 0, 0, 0));
        JButton close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        JPanel actions = new JPanel(new BorderLayout());
        actions.setBorder(BorderFactory.createEmptyBorder(px(6), px(12), px(6), px(12)));
        actions.add(close, BorderLayout.EAST);
        panel.add(actions, BorderLayout.CENTER);
        return panel;
    }

    private int px(int pixels) {
        return UiZoom.scale(pixels, editor.configManager.getUiZoom());
    }

    private void installSearchShortcut() {
        int modifier = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_F, modifier), "focus-help-search");
        getRootPane().getActionMap().put("focus-help-search", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                search.requestFocusInWindow();
                search.selectAll();
            }
        });
    }

    private void openTopic(String requested) {
        String id = canonicalTopic(requested);
        Topic topic = TOPICS.stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
        if (topic == null) {
            search.setText(requested == null ? "" : requested.trim());
            search.requestFocusInWindow();
            return;
        }
        updatingTopics = true;
        try {
            if (!search.getText().isEmpty()) search.setText("");
        } finally {
            updatingTopics = false;
        }
        filterTopics(topic);
        if (topic.id().equals("reference")) SwingUtilities.invokeLater(() -> {
            search.requestFocusInWindow();
            search.selectAll();
        });
    }

    private void searchChanged() {
        if (!updatingTopics) filterTopics(selected);
    }

    private void filterTopics(Topic preferred) {
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        matchingCommands = query.isEmpty() ? List.of() : findCommands(query);
        updatingTopics = true;
        try {
            topicModel.clear();
            for (Topic topic : TOPICS) {
                if (matches(topic, query)) topicModel.addElement(topic);
            }
            if (preferred != null && topicModel.contains(preferred)) topicList.setSelectedValue(preferred, true);
            else if (!topicModel.isEmpty()) topicList.setSelectedIndex(0);
        } finally {
            updatingTopics = false;
        }
        resultCount.setVisible(!query.isEmpty());
        resultCount.setText(topicModel.size() + " matching topic" + (topicModel.size() == 1 ? "" : "s"));
        Topic next = topicList.getSelectedValue();
        if (next != null) select(next);
        else {
            selected = null;
            render();
        }
    }

    private boolean matches(Topic topic, String query) {
        if (query.isEmpty()) return true;
        if (topic.id().equals("reference") && !matchingCommands.isEmpty()) return true;
        String content = switch (topic.id()) {
            case "start" -> INTRO_SEARCH;
            case "settings" -> SETTINGS_SEARCH;
            case "settings-reference" -> editor.configManager.typedSettingsReference();
            default -> editor.helpService.getHelpText(topic.id().equals("reference") ? "" : topic.id(), editor.VERSION);
        };
        String haystack = (topic.title() + " " + topic.group() + " " + topic.summary() + " " + content).toLowerCase(Locale.ROOT);
        for (String word : query.split("\\s+")) if (!haystack.contains(word)) return false;
        return true;
    }

    private void select(Topic topic) {
        selected = topic;
        render();
        articleScroll.getVerticalScrollBar().setValue(0);
    }

    private void render() {
        article.setBackground(editor.configManager.getNormalColor());
        if (selected == null) {
            article.setText(page("No results", "Try another word or a command name, such as :lsp.", ""));
        } else if (selected.id().equals("reference") && !matchingCommands.isEmpty()) {
            article.setText(page(selected.title(), "Documented commands matching your search.", commandResults()));
        } else {
            String content = switch (selected.id()) {
                case "start" -> intro();
                case "settings" -> settings();
                case "settings-reference" -> settingsReference();
                default -> referenceContent(selected);
            };
            article.setText(page(selected.title(), selected.summary(), content + relatedTopics(selected.id())));
        }
        article.setCaretPosition(0);
        renderedAppearance = appearanceKey();
    }

    private String appearanceKey() {
        return editor.configManager.getThemeId() + ":" + editor.configManager.getEditorForeground().getRGB()
            + ":" + editor.configManager.getNormalColor().getRGB() + ":" + editor.configManager.getUiZoom()
            + ":" + editor.configManager.getUiFontFamily() + ":" + editor.configManager.getUiFontSize();
    }

    private List<String> findCommands(String query) {
        String[] words = query.split("\\s+");
        var rows = new java.util.LinkedHashSet<String>();
        for (var topic : TOPICS) {
            String reference = editor.helpService.getHelpText(topic.id().equals("reference") ? "" : topic.id(), editor.VERSION);
            boolean inExample = false;
            for (String source : reference.split("\\R")) {
                String line = source.strip();
                if (line.equals("```")) {
                    inExample = !inExample;
                    continue;
                }
                if (inExample || !line.startsWith(":")) continue;
                String searchable = line.toLowerCase(Locale.ROOT);
                if (java.util.Arrays.stream(words).allMatch(searchable::contains)) rows.add(line);
            }
        }
        return List.copyOf(rows);
    }

    private String commandResults() {
        var cells = new ArrayList<String>();
        for (String line : matchingCommands) {
            String[] columns = line.split("\\s{2,}", 2);
            cells.add("<tr><td class='command' valign='top'><code>" + mark(columns[0])
                + "</code></td><td>" + (columns.length == 2 ? mark(columns[1]) : "") + "</td></tr>");
        }
        int count = matchingCommands.size();
        var html = new StringBuilder("<h2>").append(count).append(count == 1 ? " match" : " matches").append("</h2>");
        flushRows(cells, html);
        return html.toString();
    }

    private String referenceContent(Topic topic) {
        String raw = editor.helpService.getHelpText(topic.id().equals("reference") ? "" : topic.id(), editor.VERSION);
        List<String> rows = new ArrayList<>();
        StringBuilder html = new StringBuilder();
        boolean inExample = false;
        for (String source : raw.split("\\R")) {
            String line = source.trim();
            if (line.equals("```")) {
                flushRows(rows, html);
                html.append(inExample ? "</pre>" : "<pre>");
                inExample = !inExample;
                continue;
            }
            if (inExample) {
                html.append(mark(source)).append('\n');
                continue;
            }
            if (line.isEmpty() || line.startsWith("Help:") || line.startsWith("Shed v")
                || line.equals("note: this is a help buffer. use :q to return.")) continue;
            if (line.startsWith("## ") || line.matches("[A-Z][A-Z /&-]+") && line.length() < 42) {
                flushRows(rows, html);
                html.append("<h2>").append(mark(line.startsWith("## ") ? line.substring(3) : line)).append("</h2>");
                continue;
            }
            String[] columns = line.split("\\s{2,}", 2);
            if (columns.length == 2 && !columns[0].isBlank() && columns[0].length() < 50) {
                rows.add("<tr><td class='command' valign='top'><code>" + mark(columns[0])
                    + "</code></td><td>" + mark(columns[1]) + "</td></tr>");
            } else {
                flushRows(rows, html);
                html.append("<p>").append(mark(line)).append("</p>");
            }
        }
        if (inExample) html.append("</pre>");
        flushRows(rows, html);
        return html.toString();
    }

    private static String relatedTopics(String topic) {
        List<String> ids = switch (topic) {
            case "plain", "emacs" -> List.of("keymap", "keybind");
            case "keymap" -> List.of("plain", "emacs", "keybind");
            case "textobjects" -> List.of("surround", "reference");
            case "surround" -> List.of("textobjects");
            case "registers" -> List.of("macros");
            case "macros" -> List.of("registers");
            case "tree" -> List.of("symbols", "windows");
            case "symbols" -> List.of("lsp", "tree");
            case "windows" -> List.of("session");
            case "lsp" -> List.of("symbols", "settings-reference");
            case "tasks" -> List.of("container", "remote");
            case "git" -> List.of("tree", "remote");
            case "session" -> List.of("windows", "perf");
            case "settings-reference" -> List.of("settings");
            case "perf" -> List.of("session", "lsp");
            case "remote" -> List.of("docker", "tasks");
            case "docker" -> List.of("compose", "container");
            case "compose", "container" -> List.of("docker", "tasks");
            case "database" -> List.of("tasks");
            case "update" -> List.of("settings-reference");
            case "keybind" -> List.of("keymap", "commands");
            case "commands" -> List.of("settings", "reference");
            case "reference" -> List.of("keymap", "commands");
            default -> List.of();
        };
        if (ids.isEmpty()) return "";
        List<String> links = ids.stream()
            .flatMap(id -> TOPICS.stream().filter(target -> target.id().equals(id)))
            .map(target -> "<a href='shed:" + target.id() + "'>" + escape(target.title()) + "</a>")
            .toList();
        return "<h2>Related " + (links.size() == 1 ? "topic" : "topics") + "</h2><p>"
            + String.join(" · ", links) + "</p>";
    }

    private static void flushRows(List<String> rows, StringBuilder html) {
        if (rows.isEmpty()) return;
        html.append("<table width='100%' cellspacing='0' cellpadding='7'>");
        for (String row : rows) html.append(row);
        html.append("</table>");
        rows.clear();
    }

    private String intro() {
        return "<h2>Make your first edit</h2>"
            + "<p>Choose <b>File → Open File</b> or use the shortcut below. You can type directly with the default Plain profile. "
            + "Save the edit, then use Find to look up text in the current file.</p>"
            + exampleBlock("Ctrl/Cmd+O    Open a file\nCtrl/Cmd+S    Save your edit\nCtrl/Cmd+F    Find text")
            + "<h2>Where to go next</h2>"
            + "<p><a href='shed:plain'>Plain editing</a>&nbsp;shows everyday shortcuts. "
            + "<a href='shed:keymap'>Keymap profiles</a>&nbsp;covers Vim and Emacs. "
            + "<a href='shed:tree'>File explorer</a>&nbsp;helps you browse a workspace.</p>"
            + "<p>Use <code>Ctrl/Cmd+Shift+P</code> for the command palette. "
            + "In Vim mode, <code>:help topic</code> opens the matching page. F1 opens Help from any profile.</p>"
            + "<h2>Local by default</h2>"
            + "<p>Shed is a desktop editor. Language services, Git, tasks, containers, and remote connections "
            + "use installed tools or explicit actions. <a href='shed:lsp'>Language services</a>&nbsp;and "
            + "<a href='shed:perf'>performance diagnostics</a>&nbsp;have their own guides.</p>";
    }

    private String settings() {
        return "<h2>Configure Shed</h2>"
            + "<p>Open <b>File → Settings</b> and search for a setting. For example, search <b>line numbers</b> "
            + "and choose Relative. In the command prompt, you can try the same change for this session or save it to your user config.</p>"
            + exampleBlock(":set line.numbers=relative\n:set! line.numbers=relative")
            + "<p>In Settings, choose <b>More → Open TOML</b> to edit the user config directly. Shed reloads valid saved TOML changes.</p>"
            + "<p>Project overrides can live in <code>.shed.toml</code>. Shed asks before trusting them on first open.</p>"
            + "<h2>Find a setting</h2>"
            + "<p><code>:config inspector</code> opens the typed settings inspector. "
            + "<a href='shed:settings-reference'>Open the complete settings reference</a> for every key and default.</p>"
            + "<p>See <a href='shed:keymap'>keymap profiles</a> and <a href='shed:keybind'>custom keybindings</a> "
            + "for keyboard configuration.</p>";
    }

    private String settingsReference() {
        String query = search.getText().trim();
        List<TypedSettings.Descriptor> descriptors = query.isEmpty()
            ? editor.configManager.typedSettingDescriptors() : editor.configManager.searchTypedSettings(query);
        StringBuilder html = new StringBuilder("<h2>Read a setting</h2>"
            + "<p>Each entry shows its key, default, allowed values, and when a change takes effect. "
            + "For example, search <b>ui.zoom</b> to find the interface scale. Use <code>:config inspector</code> to change it.</p>"
            + exampleBlock("ui.zoom    Interface scale\nDefault    1.0\nAllowed    0.5–4.0"));
        html.append("<p>").append(descriptors.size()).append(" setting")
            .append(descriptors.size() == 1 ? "" : "s").append(" shown</p>");
        for (TypedSettings.Descriptor descriptor : descriptors) {
            html.append("<h2><code>").append(mark(descriptor.key())).append("</code></h2>")
                .append("<p>").append(mark(descriptor.description())).append("</p>")
                .append("<table width='100%' cellspacing='0' cellpadding='7'>")
                .append("<tr><td>Type</td><td>").append(mark(descriptor.type())).append("</td></tr>")
                .append("<tr><td>Default</td><td><code>").append(mark(descriptor.defaultValue())).append("</code></td></tr>")
                .append("<tr><td>Allowed</td><td>").append(mark(descriptor.allowedValues())).append("</td></tr>")
                .append("<tr><td>Applies</td><td>").append(mark(descriptor.applyBehavior())).append("</td></tr>")
                .append("</table>");
        }
        return html.toString();
    }

    private String exampleBlock(String source) {
        return "<pre>" + mark(source) + "</pre>";
    }

    private String page(String title, String summary, String content) {
        Color foreground = editor.configManager.getEditorForeground();
        Color background = editor.configManager.getNormalColor();
        Color accent = AccessibilitySupport.readableText(editor.configManager.getCaretColor(), background);
        Color muted = AccessibilitySupport.readableText(editor.configManager.getMutedForegroundColor(), background);
        Color divider = editor.configManager.getSubtleBorderColor();
        Color example = blend(background, accent, 0.08);
        String configuredFont = editor.configManager.getUiFontFamily();
        String font = configuredFont == null || configuredFont.isBlank() ? Font.SANS_SERIF : configuredFont.replace("'", "");
        int size = UiZoom.scale(Math.max(12, editor.configManager.getUiFontSize()), editor.configManager.getUiZoom());
        int titleSize = UiZoom.scale(22, editor.configManager.getUiZoom());
        int headingSize = UiZoom.scale(15, editor.configManager.getUiZoom());
        return "<html><head><style type='text/css'>"
            + "body { font-family:'" + escape(font) + "'; font-size:" + size + "pt; color:" + hex(foreground)
            + "; background:" + hex(background) + "; margin:" + px(16) + "px " + px(22) + "px; }"
            + "h1 { font-size:" + titleSize + "pt; margin:0 0 " + px(6) + "px 0; }"
            + "h2 { font-size:" + headingSize + "pt; margin:" + px(20) + "px 0 " + px(6) + "px 0; }"
            + "p, li, td { line-height:1.3; } p { margin:" + px(6) + "px 0 " + px(10) + "px 0; }"
            + "td { border-bottom:1px solid " + hex(divider) + "; } .command { background-color:" + hex(example) + "; }"
            + "a { color:" + hex(accent) + "; } code, pre { font-family:monospace; font-size:" + size + "pt; }"
            + "pre { background-color:" + hex(example) + "; border-left:2px solid " + hex(accent) + "; padding:" + px(10) + "px; }"
            + "</style></head><body><h1>" + escape(title) + "</h1><p style='color:" + hex(muted) + "'>" + escape(summary) + "</p>"
            + "<div style='border-top:1px solid " + hex(divider) + "; margin-top:" + px(12) + "px;'></div>"
            + content + "</body></html>";
    }

    private String mark(String source) {
        if (source == null) return "";
        String query = search.getText().trim();
        if (query.isEmpty()) return escape(source);
        String needle = query.split("\\s+", 2)[0];
        String lower = source.toLowerCase(Locale.ROOT);
        int cursor = 0;
        int next;
        StringBuilder result = new StringBuilder();
        while ((next = lower.indexOf(needle.toLowerCase(Locale.ROOT), cursor)) >= 0) {
            result.append(escape(source.substring(cursor, next)));
            result.append("<b><u>").append(escape(source.substring(next, next + needle.length()))).append("</u></b>");
            cursor = next + needle.length();
        }
        return result.append(escape(source.substring(cursor))).toString();
    }

    private static String canonicalTopic(String value) {
        String topic = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return switch (topic) {
            case "", "open", "home", "intro", "getting-started" -> "start";
            case "all", "full", "reference" -> "reference";
            case "config", "configuration" -> "settings";
            case "keymaps" -> "keymap";
            case "split", "vsplit" -> "windows";
            case "reg" -> "registers";
            case "macro" -> "macros";
            case "text-objects", "objects" -> "textobjects";
            case "completion" -> "lsp";
            case "symbol", "sym" -> "symbols";
            case "task" -> "tasks";
            case "docker-compose" -> "compose";
            case "containers" -> "docker";
            case "devcontainer" -> "container";
            case "remotes" -> "remote";
            case "db" -> "database";
            case "updates" -> "update";
            case "sessions" -> "session";
            case "performance" -> "perf";
            case "keybinding", "keybindings" -> "keybind";
            case "alias", "aliases" -> "commands";
            default -> topic;
        };
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String hex(Color color) {
        return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
    }

    private static Color blend(Color first, Color second, double ratio) {
        return new Color((int) Math.round(first.getRed() * (1 - ratio) + second.getRed() * ratio),
            (int) Math.round(first.getGreen() * (1 - ratio) + second.getGreen() * ratio),
            (int) Math.round(first.getBlue() * (1 - ratio) + second.getBlue() * ratio));
    }

    private final class TopicRenderer extends JPanel implements ListCellRenderer<Topic> {
        private final JLabel group = new JLabel();
        private final DefaultListCellRenderer title = new DefaultListCellRenderer();

        TopicRenderer() {
            super(new BorderLayout());
            add(group, BorderLayout.NORTH);
            add(title, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Topic> list, Topic topic, int index,
                                                       boolean selected, boolean focused) {
            title.getListCellRendererComponent(list, topic.title(), index, selected, focused);
            int line = list.getFontMetrics(list.getFont()).getHeight();
            int vertical = Math.max(px(4), (px(38) - line) / 2);
            title.setBorder(BorderFactory.createCompoundBorder(title.getBorder(),
                BorderFactory.createEmptyBorder(vertical, px(8), vertical, px(4))));
            boolean showGroup = index == 0 || index > 0 && !topic.group().equals(topicModel.get(index - 1).group());
            group.setVisible(showGroup);
            group.setText(topic.group());
            group.setFont(list.getFont().deriveFont(Math.max(8f, list.getFont().getSize2D() * 0.76f)));
            group.setForeground(editor.configManager.getMutedForegroundColor());
            group.setBorder(BorderFactory.createEmptyBorder(px(index == 0 ? 4 : 12), px(8), px(5), px(4)));
            setBackground(list.getBackground());
            setToolTipText(topic.summary());
            getAccessibleContext().setAccessibleName(topic.title());
            return this;
        }
    }

    private static final String INTRO_SEARCH = "open file edit save find Ctrl/Cmd+O Ctrl/Cmd+S Ctrl/Cmd+F command palette Vim Emacs local desktop";
    private static final String SETTINGS_SEARCH = "config.toml .shed.toml reload set inspector reference keymap Open TOML line.numbers relative";
}
