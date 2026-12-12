package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import com.formdev.flatlaf.FlatClientProperties;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.ButtonModel;
import javax.swing.JPanel;

final class SourceControlPanel implements ToolWindowHost.ToolSurface {
    enum Section {
        WORKING_COPY("Working Copy", "git changes"), HISTORY("History", "git history"),
        COMPARE("Compare", "git diff"), PULL_REQUESTS("Pull Requests", "github prs"),
        BRANCHES("Branches", "git branches"), REPOSITORY("Worktrees & Stashes", "git worktrees"),
        REMOTES("Remotes", "git remote"), CONFLICTS("Conflicts", "git conflicts"),
        HUNKS("Diff Hunks", "git hunks"), REFLOG("Reflog", "git reflog");

        final String label;
        final String command;
        Section(String label, String command) { this.label = label; this.command = command; }
    }

    private final Texteditor editor;
    private final JPanel panel = new JPanel(new BorderLayout());
    private final CardLayout layout = new CardLayout();
    private final JPanel pages = new JPanel(layout);
    private final GitChangesToolPanel git;
    private final Map<Section, java.io.File> sectionRoots = new EnumMap<>(Section.class);
    private final Map<Section, JPanel> sections = new EnumMap<>(Section.class);
    private final Map<Section, ButtonModel> buttons = new EnumMap<>(Section.class);
    private final ButtonGroup navigation = new ButtonGroup();
    private final javax.swing.JComboBox<String> style;
    private Section selected = Section.WORKING_COPY;

    SourceControlPanel(Texteditor editor, ToolWindowHost host) {
        this.editor = editor;
        git = new GitChangesToolPanel(editor, host);
        var sidebar = new JPanel();
        sidebar.setLayout(new javax.swing.BoxLayout(sidebar, javax.swing.BoxLayout.Y_AXIS));
        int inset = WorkbenchStyle.px(8);
        sidebar.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        for (var section : Section.values()) {
            if (section == Section.BRANCHES || section == Section.CONFLICTS) {
                sidebar.add(javax.swing.Box.createVerticalStrut(WorkbenchStyle.px(10)));
            }
            var button = FlatWorkbenchControls.toggle(section.label);
            button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            button.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
            button.setHorizontalAlignment(javax.swing.SwingConstants.LEADING);
            button.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, WorkbenchStyle.px(34)));
            button.setMinimumSize(new java.awt.Dimension(0, WorkbenchStyle.px(34)));
            button.addActionListener(event -> {
                boolean cached = sections.containsKey(section) && section != Section.PULL_REQUESTS
                    && java.util.Objects.equals(sectionRoots.get(section), editor.resolveGitRoot());
                boolean savedReview = section == Section.PULL_REQUESTS && sections.containsKey(section)
                    && editor.configManager.getGitHubReviewEnabled()
                    && java.util.Objects.equals(sectionRoots.get(section), editor.resolveGitRoot());
                if (cached || savedReview) {
                    select(section, null);
                } else {
                    String message = editor.executeCommand(section.command);
                    // Consent can be declined or a capability disabled.
                    navigation.setSelected(buttons.get(selected), true);
                    if (message != null && !message.isBlank()) editor.showMessage(message);
                }
            });
            navigation.add(button);
            buttons.put(section, button.getModel());
            sidebar.add(button);
        }
        var sidebarScroll = new javax.swing.JScrollPane(sidebar);
        sidebarScroll.setBorder(BorderFactory.createEmptyBorder());
        sidebarScroll.setHorizontalScrollBarPolicy(javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        style = new javax.swing.JComboBox<>(java.util.Arrays.stream(DiffStyle.values()).map(value -> value.label).toArray(String[]::new));
        style.setSelectedIndex(editor.configManager.getDiffStyle().ordinal());
        style.putClientProperty(AgentUiTargets.PERMISSION, AgentUiPermission.APPEARANCE);
        AccessibilitySupport.describe(style, "Diff style", "Choose Amp-style alignment or the conventional Git diff.");
        style.addActionListener(event -> {
            var choice = DiffStyle.values()[style.getSelectedIndex()];
            if (choice == editor.configManager.getDiffStyle()) return;
            try {
                editor.configManager.setAndPersist(DiffStyle.KEY, choice.value);
                refreshDiff();
            } catch (java.io.IOException error) {
                style.setSelectedIndex(editor.configManager.getDiffStyle().ordinal());
                editor.showMessage("Unable to save diff style: " + error.getMessage());
            }
        });
        var controls = new JPanel(new BorderLayout(0, inset));
        var preference = new JPanel(new BorderLayout());
        preference.setBorder(BorderFactory.createEmptyBorder(0, inset, inset, inset));
        preference.add(style);
        controls.setBorder(new javax.swing.border.AbstractBorder() {
            @Override public java.awt.Insets getBorderInsets(java.awt.Component component, java.awt.Insets insets) {
                insets.set(0, 0, 0, 1);
                return insets;
            }
            @Override public void paintBorder(java.awt.Component component, java.awt.Graphics graphics,
                    int x, int y, int width, int height) {
                graphics.setColor(javax.swing.UIManager.getColor("shed.border"));
                graphics.drawLine(x + width - 1, y, x + width - 1, y + height - 1);
            }
        });
        controls.add(sidebarScroll, BorderLayout.CENTER);
        controls.add(preference, BorderLayout.SOUTH);
        panel.add(controls, BorderLayout.WEST);
        panel.add(pages, BorderLayout.CENTER);
        pages.add(git.component(), Section.WORKING_COPY.name());
        navigation.setSelected(buttons.get(selected), true);
    }

    static ChangeDiffView diffView() {
        var view = new ChangeDiffView();
        view.putClientProperty("shed.git.diffTypography", true);
        view.putClientProperty(javax.swing.JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        return view;
    }

    static void open(Texteditor editor, Section section, JPanel page) {
        if (editor.toolWindowHost == null) return;
        var host = editor.toolWindowHost;
        host.sourceControlPanel().select(section, page);
        host.showTab(ToolWindowHost.Tab.GIT);
    }

    void select(Section section, JPanel page) {
        if (page != null) {
            page.putClientProperty("shed.agent.disabled", true);
            sectionRoots.put(section, editor.resolveGitRoot());
            var previous = sections.put(section, page);
            if (previous != null) pages.remove(previous);
            pages.add(page, section.name());
            editor.editorUiController.applyUiTheme(page);
            editor.editorUiController.applyUiFont(page);
        }
        selected = section;
        style.setVisible(section == Section.WORKING_COPY || section == Section.HISTORY || section == Section.COMPARE
            || section == Section.PULL_REQUESTS || section == Section.HUNKS);
        navigation.setSelected(buttons.get(section), true);
        if (section == Section.WORKING_COPY || section == Section.HISTORY) {
            git.setHistoryVisible(section == Section.HISTORY);
            layout.show(pages, Section.WORKING_COPY.name());
        } else {
            layout.show(pages, section.name());
        }
        pages.revalidate();
        pages.repaint();
    }

    @Override public JPanel component() { return panel; }
    @Override public void focus() { if (isGitPage()) git.focus(); }
    @Override public void refreshAppearance() {
        style.setSelectedIndex(editor.configManager.getDiffStyle().ordinal());
        git.refreshAppearance();
    }
    @Override public void refresh() { if (isGitPage()) git.refresh(); }
    GitChangesToolPanel git() { return git; }
    JPanel page(Section section) { return sections.get(section); }

    private void refreshDiff() {
        git.reloadDiff();
        if (sections.get(selected) instanceof GitComparisonPanel comparison) comparison.reloadDiff();
        if (sections.get(selected) instanceof GitHunksPanel hunks) hunks.reloadDiff();
        if (sections.get(selected) instanceof GitHubPullRequestsPanel pullRequests) pullRequests.loadDetails();
    }

    private boolean isGitPage() { return selected == Section.WORKING_COPY || selected == Section.HISTORY; }
    void observeExternalChanges(Path root, Set<String> recent) { git.observeExternalChanges(root, recent); }
    @Override public void close() { git.close(); }
}
