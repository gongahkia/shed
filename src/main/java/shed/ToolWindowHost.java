package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

/** Shared docked tool area; controllers remain the source of truth. */
final class ToolWindowHost extends JPanel implements AutoCloseable {
    enum Tab { GIT, DEBUG, TASKS, TESTS, PROBLEMS, REPLACE, SEARCH, LANGUAGE, QUICKFIX, AGENT }

    private final Texteditor editor;
    private final JTabbedPane tabs = new JTabbedPane();
    private final javax.swing.JLayeredPane bottomBody;
    private JPanel headerPanel;
    private final JPanel chatDock=new JPanel(new BorderLayout());
    private final JTabbedPane rightTabs=new JTabbedPane();
    private javax.swing.JComponent rightActions;
    private int laidOutActions=-1;
    private int rightActionsWidth(){return rightActions==null||!rightActions.isVisible()?0:rightActions.getPreferredSize().width;}
    private final Map<Tab,ToolReportPanel> reports=new EnumMap<>(Tab.class);
    private final Map<Tab, ToolSurface> surfaces = new EnumMap<>(Tab.class);
    private final Map<Tab, ToolViewport> presentations = new EnumMap<>(Tab.class);
    private final java.beans.PropertyChangeListener toolFocus = event -> {
        if (event.getNewValue() instanceof javax.swing.JComponent component) {
            for (ToolViewport view : presentations.values()) if (javax.swing.SwingUtilities.isDescendingFrom(component, view)) {
                revealFocusedControl(component); break;
            }
        }
    };
    private final Map<Tab, JDialog> detached = new EnumMap<>(Tab.class);
    private final EnumSet<Tab> hiddenDetachedForFocusMode = EnumSet.noneOf(Tab.class);
    private boolean closed;
    private boolean agentToolsRequested;
    private final Map<Tab, Runnable> dockTransitions = new EnumMap<>(Tab.class);
    private static final java.util.List<Tab> TAB_ORDER = java.util.List.of(Tab.SEARCH, Tab.GIT, Tab.DEBUG, Tab.TASKS, Tab.TESTS, Tab.PROBLEMS, Tab.REPLACE, Tab.LANGUAGE, Tab.QUICKFIX, Tab.AGENT);

    ToolWindowHost(Texteditor editor) {
        super(new BorderLayout());
        this.editor = editor;
        tabs.setName("workbench.tools");
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        AccessibilitySupport.describe(tabs, "Tool panels", "Select a tool. Scroll the strip for more tools, or use the workbench Tools menu. Escape returns to the editor.");
        KeyboardFocusSupport.installEscape(this, editor::requestActivePaneFocus);
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getStatusBarBackground()));
        setMinimumSize(new Dimension(0, 160));
        headerPanel = header();
        // Put dock actions in the tab strip, reserving their space in TabsUI.
        bottomBody = new javax.swing.JLayeredPane() {
            @Override public Dimension getPreferredSize() { return tabs.getPreferredSize(); }
            @Override public void doLayout() {
                tabs.setBounds(0, 0, getWidth(), getHeight());
                Dimension actions = headerPanel.getPreferredSize();
                headerPanel.setBounds(Math.max(0, getWidth() - actions.width), 0, actions.width,
                    headerHeight());
            }
        };
        bottomBody.add(tabs, javax.swing.JLayeredPane.DEFAULT_LAYER);
        bottomBody.add(headerPanel, javax.swing.JLayeredPane.PALETTE_LAYER);
        add(bottomBody, BorderLayout.CENTER);
        addSurface(Tab.SEARCH, title(Tab.SEARCH), () -> new WorkspaceSearchPanel(editor));
        addSurface(Tab.GIT, "Source Control", () -> new SourceControlPanel(editor, this));
        addSurface(Tab.DEBUG, "Debug", () -> new DebugToolPanel(editor, this));
        addSurface(Tab.TASKS, "Tasks", () -> new TasksToolPanel(editor, this));
        addSurface(Tab.TESTS, "Tests", () -> new TestsToolPanel(editor, this));
        addSurface(Tab.PROBLEMS, "Problems", () -> new ProblemsToolPanel(editor));
        addSurface(Tab.REPLACE, title(Tab.REPLACE), () -> new ProjectReplaceToolPanel(editor));
        addSurface(Tab.QUICKFIX, "Results", () -> new QuickfixToolPanel(editor));
        addSurface(Tab.LANGUAGE, title(Tab.LANGUAGE), () -> editor.lspController.languageServicesPanel());
        addSurface(Tab.AGENT, "Chat", () -> new AgentWorkbenchPanel(editor));
        chatDock.setName("workbench.rightDock");rightTabs.setName("workbench.rightTools");rightTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        rightTabs.addTab("Chat",presentations.get(Tab.AGENT));
        var close=new JButton(WorkbenchIcons.CLOSE);close.setName("workbench.right.close");WorkbenchStyle.quiet(close);AccessibilitySupport.describe(close,"Hide Chat","Hide Chat without closing its conversations.");close.addActionListener(e->{editor.workbenchDocks.showRight(false);editor.requestActivePaneFocus();});
        // The Chat page's own actions (Changes, New chat, CLI settings) share the tab row with Close instead of taking a second header row.
        var rightBody=new javax.swing.JLayeredPane(){public Dimension getPreferredSize(){return rightTabs.getPreferredSize();}public void doLayout(){
            if(rightActions==null&&existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents&&agents.headerActions()!=null){rightActions=agents.headerActions();add(rightActions,javax.swing.JLayeredPane.PALETTE_LAYER);rightTabs.revalidate();}
            rightTabs.setBounds(0,0,getWidth(),getHeight());close.setBounds(Math.max(0,getWidth()-headerHeight()),0,headerHeight(),headerHeight());
            if(rightActions!=null){int width=rightActionsWidth();rightActions.setBounds(Math.max(0,getWidth()-headerHeight()-width),0,width,headerHeight());if(width!=laidOutActions){laidOutActions=width;rightTabs.revalidate();rightTabs.repaint();}}
        }};
        rightBody.add(rightTabs,javax.swing.JLayeredPane.DEFAULT_LAYER);rightBody.add(close,javax.swing.JLayeredPane.PALETTE_LAYER);chatDock.add(rightBody);
        rightTabs.addChangeListener(e->{if(!closed&&rightTabs.getSelectedComponent()==presentations.get(Tab.AGENT))refresh(Tab.AGENT);});
        KeyboardFocusSupport.installEscape(chatDock,editor::requestActivePaneFocus);
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", toolFocus);
        tabs.addChangeListener(event -> selectedTabChanged());
        addHierarchyListener(event -> { if(isShowing()) refreshActive(); });
        chatDock.addHierarchyListener(event -> { if(chatDock.isShowing()) refreshActive(); });
    }

    private ToolSurface surface(Tab tab) {
        var value=surfaces.get(tab);
        return value instanceof LazyToolSurface lazy ? lazy.get() : value;
    }

    void installTerminalDock(JPanel terminal) {
        remove(bottomBody);
        add(terminal, BorderLayout.CENTER);
        revalidate();
        repaint();
    }
    private ToolSurface existingSurface(Tab tab) {
        var value=surfaces.get(tab);
        return value instanceof LazyToolSurface lazy ? lazy.peek() : value;
    }

    private JPanel header() {
        JPanel panel = new JPanel(new java.awt.GridLayout(1, 2, 0, 0));
        JButton close = new JButton(WorkbenchIcons.CLOSE);
        close.addActionListener(event -> { editor.workbenchDocks.showBottom(false); editor.requestActivePaneFocus(); });
        JButton detach = new JButton(WorkbenchIcons.DETACH);
        detach.addActionListener(event -> detachSelected());
        WorkbenchStyle.quiet(close); WorkbenchStyle.quiet(detach);
        close.setToolTipText("Hide tools"); detach.setToolTipText("Detach selected tool");
        AccessibilitySupport.describe(close, "Hide tools", "Hide the docked tool panel.");
        AccessibilitySupport.describe(detach, "Detach selected tool", "Open this tool in its own window. Closing it returns the tool to this dock.");
        panel.add(detach); panel.add(close);
        return panel;
    }

    private void addSurface(Tab tab, String title, java.util.function.Supplier<ToolSurface> factory) {
        ToolSurface surface = new LazyToolSurface(factory, actual -> {
            editor.editorUiController.applyUiTheme(actual.component());
            editor.editorUiController.applyUiFont(actual.component());
            actual.refreshAppearance();
        });
        surfaces.put(tab, surface);
        JPanel component=surface.component();
        if(tab!=Tab.AGENT){var report=new ToolReportPanel(component,title,editor::showScratchBuffer);reports.put(tab,report);component=report;}
        if (tab == Tab.REPLACE) return;
        ToolViewport view = new ToolViewport(component, () -> UiZoom.scale(switch (tab) {
            case AGENT, DEBUG -> 480;
            case SEARCH -> existingSurface(Tab.SEARCH) instanceof WorkspaceSearchPanel search && search.isReplaceMode() ? 480 : 320;
            case GIT -> 300;
            case TESTS -> 380;
            default -> 320;
        }, editor.configManager.getUiZoom()));
        presentations.put(tab, view);
        if (tab != Tab.AGENT && tab != Tab.GIT && !popupOnly(tab)) tabs.addTab(title, view);
    }

    void showTab(Tab tab) {
        if (closed) return;
        if (searchMode(tab)) {
            showSearchPopup(tab);
            return;
        }
        if (tab == Tab.LANGUAGE) {
            showLanguagePage(LanguageServicesPanel.Section.CATALOG);
            return;
        }
        ToolSurface surface = surface(tab);
        if (surface == null) return;
        if (popupOnly(tab)) {
            reports.get(tab).primary();
            var popup = detached.get(tab);
            if (popup == null || !popup.isDisplayable()) {
                popup = switch (tab) {
                    case GIT -> createToolPopup(tab, title(tab), "sourceControl.dialog", 1130, 700);
                    case DEBUG -> createToolPopup(tab, title(tab), "debug.dialog", 1080, 720);
                    case TASKS -> createToolPopup(tab, title(tab), "tasks.dialog", 980, 650);
                    case TESTS -> createToolPopup(tab, title(tab), "tests.dialog", 980, 650);
                    case PROBLEMS -> createToolPopup(tab, title(tab), "problems.dialog", 940, 540);
                    case QUICKFIX -> createToolPopup(tab, title(tab), "quickfix.dialog", 940, 540);
                    default -> throw new IllegalArgumentException("No popup for " + tab);
                };
            }
            surface.refreshAppearance();
            surface.refresh();
            popup.setVisible(true);
            popup.toFront();
            focus(tab);
            return;
        }
        if(tab==Tab.AGENT)agentToolsRequested=true;
        JDialog dialog = detached.get(tab);
        if (dialog != null && dialog.isDisplayable()) {
            dialog.setVisible(true);
            dialog.toFront();
            surface.refresh();
            return;
        }
        boolean right=tab==Tab.AGENT;
        if(right){rightTabs.setSelectedComponent(presentations.get(tab));editor.workbenchDocks.showRight(true);}
        else {tabs.setSelectedComponent(presentations.get(tab));editor.workbenchDocks.preferBottomHeight(preferredHeight(tab));editor.showToolWindow();}
        if(reports.containsKey(tab))reports.get(tab).primary();
        surface.refreshAppearance();surface.refresh();
    }
    GitChangesToolPanel gitPanel(){return sourceControlPanel().git();}
    SourceControlPanel sourceControlPanel(){return (SourceControlPanel)surface(Tab.GIT);}
    /** Built tool surfaces only: enumerating UI targets must not construct every lazy panel on the EDT. Unbuilt tools stay reachable through the action/panel.* targets, which build on demand. */
    Map<Tab,JPanel> agentSurfaces(){var result=new EnumMap<Tab,JPanel>(Tab.class);surfaces.forEach((tab,ignored)->{var built=existingSurface(tab);if(built!=null)result.put(tab,built.component());});return result;}
    void toggleRight(Tab tab){if(isSelected(tab)&&tab==Tab.AGENT)editor.workbenchDocks.showRight(false);else showTab(tab);}
    JPanel rightDock(){return chatDock;}
    boolean rightVisible(){return editor.workbenchDocks!=null&&editor.workbenchDocks.rightVisible();}
    void showReport(Tab tab, String title, String text) {
        if (closed) return;
        if (tab == Tab.LANGUAGE) surface(tab);
        else showTab(tab);
        var report = reports.get(tab);
        if (report != null) {
            if (report.show(title, text)) {
                editor.editorUiController.applyUiTheme(report);
                editor.editorUiController.applyUiFont(report);
            }
            report.appearance(editor.resolveUiFont(), editor.resolveEditorFont());
        }
        if (tab == Tab.LANGUAGE) showLanguagePopup();
    }
    void addSelectionToChat(EditorPane pane){
        if(pane==null||pane.isDisposed()||!editor.editorPanes.contains(pane)||pane.getBuffer()==null||pane.getBuffer().isLargeFile()||pane.getAlternateComponent()!=null||pane.isMarkdownPreview()||pane.getTerminalPane()!=null){editor.showMessage("Add to chat works on a text selection in a source editor.");return;}
        if(editor.agentOwnsEditor()){editor.showMessage("An agent has control · Take Back Control (Ctrl+Shift+Esc) first.");return;}
        var area=pane.getTextArea();int start=area.getSelectionStart(),end=area.getSelectionEnd();
        if(start==end||end-start>8192){editor.showMessage("Select 1–8,192 UTF-16 units to add to chat.");return;}
        var root=editor.workspaceController.activeRoot();if(root==null){editor.showMessage("Open a project before adding chat context.");return;}
        var buffer=pane.getBuffer();String path=buffer.getDisplayName();
        if(buffer.hasFilePath()){var file=buffer.getFile().toPath().toAbsolutePath().normalize();if(!file.startsWith(root)){editor.showMessage("Selection belongs to another project.");return;}path=root.relativize(file).toString();}
        try{var context=new AgentCliChatPanel.SelectionContext(root,path,buffer.documentRevision(),start,end,area.getDocument().getText(start,end-start));
            if(!(surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)){editor.showMessage("Agent chat is unavailable in this window.");return;}
            if(!agents.addSelection(context)&&!agents.hasChat()){editor.showMessage("Agent chat is unavailable in this window.");return;}
            showAgentChat(); // refusals are explained inline in the chat status line
        }catch(javax.swing.text.BadLocationException|IllegalArgumentException invalid){editor.showMessage("Selection is unavailable; select the source again.");}
    }

    void observeAgentFiles(java.nio.file.Path root,java.util.List<ExternalChangeSnapshot.Change> changes,java.util.Set<String> recent){
        var marks=FileChangeMarks.from(root,changes);var pulses=FileChangeMarks.recent(root,recent);
        if(editor.fileExplorer!=null)editor.fileExplorer.observeChanges(marks,pulses);
        for(var pane:editor.editorPanes)if(pane.getAlternateComponent() instanceof FileTreePanel tree)tree.observeChanges(marks,pulses);
        if(existingSurface(Tab.GIT) instanceof SourceControlPanel scm)scm.observeExternalChanges(root,recent);
    }
    void observedSourceReady(){if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.observedSourceReady();}
    EditorPane followedAgentSource(FileBuffer buffer){return existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents?agents.followedSource(buffer):null;}
    void pauseAgentFollowing(){if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.pauseFollowing();}
    void retireAgentPresentation(){if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.retirePresentation();}
    void showObservedChange(java.nio.file.Path path){if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents&&agents.selectObserved(path))showTab(Tab.AGENT);}
    void decorateExplorer(FileTreePanel tree){if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.decorateExplorer(tree);}
    void showAgentReview() {
        if (surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents) agents.showReview();
        showTab(Tab.AGENT);
    }
    void showAgentChat(){showTab(Tab.AGENT);if(existingSurface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.showChat();}
    void showAgentChanges(){if(surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents)agents.showLiveChanges();showTab(Tab.AGENT);}

    java.util.Map<String,Object> watchAgentChanges(String action,String name){
        if(!(surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents))throw WorkspaceApiException.invalidRequest("Agents unavailable");
        return agents.watch(action,name);
    }
    void showAgentProposal(String proposal) {
        if (surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents) agents.showReview(proposal);
        editor.showMessage("Agent changes ready for review · :agent proposals");
    }

    /** Focus is an explicit user-navigation action, never a side effect of refresh/completion. */
    void focus(Tab tab) {
        ToolSurface surface = surfaces.get(tab);
        if (surface != null) javax.swing.SwingUtilities.invokeLater(() -> {
            if (!closed && surface.component().isShowing()) surface.focus();
        });
    }

    void showAgentAction(AgentAction action) {
        if (surface(Tab.AGENT) instanceof AgentWorkbenchPanel agents) agents.showAction(action);
        showTab(Tab.AGENT);
    }

    private int preferredHeight(Tab tab){return UiZoom.scale(switch(tab){case DEBUG -> 520;case TESTS -> 420;default -> 360;},editor.configManager.getUiZoom());}
    private void selectedTabChanged() {if(editor.workbenchDocks!=null&&isVisible())for(var tab:presentations.keySet())if(tabs.getSelectedComponent()==presentations.get(tab))editor.workbenchDocks.preferBottomHeight(preferredHeight(tab));refreshActive();}

    boolean isSelected(Tab tab) {
        if (searchMode(tab)) {
            var dialog = detached.get(Tab.SEARCH);
            return dialog != null && dialog.isShowing()
                && searchPanel().isReplaceMode() == (tab == Tab.REPLACE);
        }
        ToolSurface surface = surfaces.get(tab);
        JDialog dialog = detached.get(tab);
        if (dialog != null && dialog.isDisplayable() && dialog.isVisible()) return true;
        if (popupOnly(tab)) return false;
        if(tab==Tab.AGENT)return rightVisible()&&rightTabs.getSelectedComponent()==presentations.get(tab);
        return surface != null && tabs.getSelectedComponent() == presentations.get(tab) && isVisible();
    }

    void refresh(Tab tab) {
        if (closed) return;
        ToolSurface surface = surfaces.get(tab);
        if (surface != null) { if(isSelected(tab)) surface=surface(tab); surface.refresh(); }
    }

    ProjectReplaceToolPanel replacePanel() { return (ProjectReplaceToolPanel) surface(Tab.REPLACE); }

    void invalidateReplacementPreview() {
        if (existingSurface(Tab.REPLACE) instanceof ProjectReplaceToolPanel replace) replace.invalidatePreview();
    }

    WorkspaceSearchPanel searchPanel() {
        ToolSurface surface = surface(Tab.SEARCH);
        return surface instanceof WorkspaceSearchPanel panel ? panel : null;
    }

    ProblemsToolPanel problemsPanel() {
        ToolSurface surface = surface(Tab.PROBLEMS);
        return surface instanceof ProblemsToolPanel panel ? panel : null;
    }

    void refreshAppearance() {
        headerPanel.setBackground(editor.configManager.getStatusBarBackground());
        tabs.setFont(editor.resolveUiFont());
        int size = headerHeight();
        for (var action : headerPanel.getComponents()) action.setPreferredSize(new Dimension(size, size));
        tabs.setUI(new WorkbenchStyle.TabsUI() {
            @Override protected java.awt.Insets getTabAreaInsets(int placement) {
                return new java.awt.Insets(0, 0, 0, headerHeight() * 2);
            }
        });
        rightTabs.setFont(editor.resolveUiFont());rightTabs.setUI(new WorkbenchStyle.TabsUI(){protected java.awt.Insets getTabAreaInsets(int placement){return new java.awt.Insets(0,0,0,headerHeight()+rightActionsWidth());}});
        for(var report:reports.values())report.appearance(editor.resolveUiFont(),editor.resolveEditorFont());
        for (ToolSurface surface : surfaces.values()) surface.refreshAppearance();
        for (ToolViewport view : presentations.values()) view.revalidate();
    }

    private int headerHeight() {
        UiDensity density = editor.configManager.getUiDensity();
        return density == UiDensity.DEFAULT ? UiZoom.scale(40, editor.configManager.getUiZoom())
            : density.controlHeight(tabs.getFontMetrics(tabs.getFont()), editor.configManager.getUiZoom());
    }

    void refreshDensity() {
        int size = headerHeight();
        for (var action : headerPanel.getComponents()) action.setPreferredSize(new Dimension(size, size));
        if (tabs.getUI() instanceof WorkbenchStyle.TabsUI ui) ui.refreshDensity();
        revalidate(); repaint();
    }

    void refreshActive() {
        if (closed) return;
        for(var tab:java.util.List.of(Tab.GIT,Tab.AGENT))if(isSelected(tab))surface(tab).refresh();
        for (Map.Entry<Tab, ToolSurface> entry : surfaces.entrySet()) {
            if (isVisible() && presentations.containsKey(entry.getKey())
                && tabs.getSelectedComponent() == presentations.get(entry.getKey())) {
                surface(entry.getKey()).refresh();
                return;
            }
        }
    }

    record FocusState(Map<String,Object> dockState, JDialog terminalPopup) { }
    FocusState hideForFocusMode(){
        var terminal = editor.terminalController.workbench().popup();
        var state = new FocusState(captureDockState(), terminal != null && terminal.isVisible() ? terminal : null);
        if (state.terminalPopup() != null) state.terminalPopup().setVisible(false);
        hiddenDetachedForFocusMode.clear();
        for(var entry:detached.entrySet())if(entry.getValue().isVisible()){hiddenDetachedForFocusMode.add(entry.getKey());entry.getValue().setVisible(false);}
        editor.hideToolWindow();return state;
    }
    void restoreAfterFocusMode(FocusState state){
        restoreDockSelections(state.dockState(),false);
        if (state.terminalPopup() != null && state.terminalPopup() == editor.terminalController.workbench().popup()) {
            state.terminalPopup().setVisible(true);
        }
        for(Tab tab:EnumSet.copyOf(hiddenDetachedForFocusMode)){var dialog=detached.get(tab);if(dialog!=null&&dialog.isDisplayable())dialog.setVisible(true);}hiddenDetachedForFocusMode.clear();
    }

    private static boolean popupOnly(Tab tab) {
        return tab != Tab.AGENT;
    }

    void showLanguagePage(LanguageServicesPanel.Section page) {
        if (closed) return;
        var language = (LanguageServicesPanel) surface(Tab.LANGUAGE);
        reports.get(Tab.LANGUAGE).primary();
        language.select(page);
        showLanguagePopup();
    }

    void showLanguageService(ManagedLanguageCatalog.Entry entry) {
        if (closed) return;
        var language = (LanguageServicesPanel) surface(Tab.LANGUAGE);
        reports.get(Tab.LANGUAGE).primary();
        language.selectService(entry);
        showLanguagePopup();
    }

    private void showLanguagePopup() {
        var existing = detached.get(Tab.LANGUAGE);
        var popup = existing == null || !existing.isDisplayable()
            ? createToolPopup(Tab.LANGUAGE, title(Tab.LANGUAGE), "language.dialog", 960, 680) : existing;
        if (popup.isVisible()) {
            popup.toFront();
            focus(Tab.LANGUAGE);
            return;
        }
        // Complete palette/command dispatch before entering the document-modal event loop.
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (closed || detached.get(Tab.LANGUAGE) != popup || popup.isVisible()) return;
            focus(Tab.LANGUAGE);
            popup.setVisible(true);
        });
    }

    private static boolean searchMode(Tab tab) {
        return tab == Tab.SEARCH || tab == Tab.REPLACE;
    }

    private void showSearchPopup(Tab mode) {
        var search = searchPanel();
        var surface = surface(mode);
        reports.get(Tab.SEARCH).primary();
        if (mode == Tab.REPLACE) reports.get(mode).primary();
        search.showReplacement(mode == Tab.REPLACE ? reports.get(Tab.REPLACE) : null);
        surface.refreshAppearance();
        surface.refresh();
        var existing = detached.get(Tab.SEARCH);
        if (existing != null && existing.isDisplayable()) {
            existing.setVisible(true);
            existing.toFront();
            if (mode == Tab.REPLACE) replacePanel().schedulePreview();
            focus(mode);
            return;
        }
        var dialog = createToolPopup(Tab.SEARCH, "Find and Replace in Files", "workspaceSearch.dialog", 960, 650);
        dialog.setVisible(true);
        if (mode == Tab.REPLACE) replacePanel().schedulePreview();
        focus(mode);
    }

    private JDialog createToolPopup(Tab tab, String title, String name, int width, int height) {
        var dialog = new JDialog(editor, title, false);
        if (tab == Tab.LANGUAGE) dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setName(name);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        dialog.add(presentations.get(tab), BorderLayout.CENTER);
        var footer = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING));
        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dismissPopup(tab));
        footer.add(close);
        dialog.add(footer, BorderLayout.SOUTH);
        KeyboardFocusSupport.installEscape(dialog.getRootPane(), () -> dismissPopup(tab));
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) { dismissPopup(tab); }
        });
        editor.editorUiController.prepareDialog(dialog, width, height);
        dialog.pack();
        dialog.setLocationRelativeTo(editor);
        detached.put(tab, dialog);
        return dialog;
    }

    void dismissSearchPopup() { dismissPopup(Tab.SEARCH); }

    void dismissPopup(Tab tab) {
        JDialog dialog = detached.remove(tab);
        if (dialog == null) return;
        hiddenDetachedForFocusMode.remove(tab);
        if (tab == Tab.SEARCH) {
            searchPanel().cancel();
            if (existingSurface(Tab.REPLACE) instanceof ProjectReplaceToolPanel replace) replace.popupDismissed();
        }
        dialog.dispose();
        editor.requestActivePaneFocus();
    }

    private void detachSelected() {
        for (Map.Entry<Tab, ToolSurface> entry : surfaces.entrySet()) {
            if (presentations.containsKey(entry.getKey()) && tabs.getSelectedComponent() == presentations.get(entry.getKey())) {
                detach(entry.getKey(), surface(entry.getKey()));
                return;
            }
        }
    }

    private void detach(Tab tab, ToolSurface surface) { detach(tab, surface, false); }

    private void detach(Tab tab, ToolSurface surface, boolean restoring) {
        if (closed || detached.containsKey(tab) || tab==Tab.AGENT || tab==Tab.GIT || popupOnly(tab)) return;
        tabs.remove(presentations.get(tab));
        JDialog dialog = new JDialog(editor, title(tab), false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(dialog.getRootPane(), dialog::dispose);
        dialog.setLayout(new BorderLayout());
        dialog.add(presentations.get(tab), BorderLayout.CENTER);
        dialog.getRootPane().putClientProperty(WorkbenchToolWindowPlacement.MANAGED_BOUNDS_PROPERTY, Boolean.TRUE);
        editor.editorUiController.prepareDialog(dialog, 820, 500);
        dialog.pack();
        dockTransitions.put(tab, WorkbenchToolWindowPlacement.restore(editor, dialog, surfaceType(tab), "panel"));
        if (restoring) dialog.setAutoRequestFocus(false);
        detached.put(tab, dialog);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent event) { reattach(tab, surface, dialog); }
        });
        if (!editor.goyoModeEnabled) dialog.setVisible(true);
        else hiddenDetachedForFocusMode.add(tab);
        surface.refresh();
        if (!restoring) focus(tab);
    }

    private void reattach(Tab tab, ToolSurface surface, Window dialog) {
        if (detached.get(tab) != dialog) return;
        detached.remove(tab);
        Runnable dock = dockTransitions.remove(tab);
        if (closed || editor.closingDown || !editor.isDisplayable()) return;
        if (dock != null) dock.run();
        ToolViewport presentation = presentations.get(tab);
        if (presentation.getParent() != null) presentation.getParent().remove(presentation);
        int index = 0;
        for (Tab candidate : TAB_ORDER) {
            if (candidate == tab) break;
            if (candidate!=Tab.AGENT&&candidate!=Tab.GIT&&!popupOnly(candidate)&&!detached.containsKey(candidate)) index++;
        }
        tabs.insertTab(title(tab), null, presentation, null, Math.min(index, tabs.getTabCount()));
        tabs.setSelectedComponent(presentations.get(tab));
        tabs.revalidate();
        if (!editor.goyoModeEnabled) showTab(tab);
    }

    static String title(Tab tab) {
        return switch (tab) { case GIT -> "Source Control"; case DEBUG -> "Debug"; case TASKS -> "Tasks"; case TESTS -> "Tests"; case PROBLEMS -> "Problems"; case REPLACE -> "Replace in Files"; case SEARCH -> "Find in Files"; case LANGUAGE -> "Language Services"; case QUICKFIX -> "Results"; case AGENT -> "Chat"; };
    }

    private static WorkbenchLayout.SurfaceType surfaceType(Tab tab) {
        return switch (tab) {
            case GIT -> WorkbenchLayout.SurfaceType.GIT;
            case DEBUG -> WorkbenchLayout.SurfaceType.DEBUGGER;
            case TASKS -> WorkbenchLayout.SurfaceType.TASKS;
            case TESTS -> WorkbenchLayout.SurfaceType.TESTS;
            case PROBLEMS -> WorkbenchLayout.SurfaceType.PROBLEMS;
            case REPLACE -> WorkbenchLayout.SurfaceType.REPLACE;
            case SEARCH -> WorkbenchLayout.SurfaceType.SEARCH;
            case LANGUAGE -> WorkbenchLayout.SurfaceType.LANGUAGE;
            case QUICKFIX -> WorkbenchLayout.SurfaceType.QUICKFIX;
            case AGENT -> WorkbenchLayout.SurfaceType.AGENT;
        };
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removePropertyChangeListener("permanentFocusOwner", toolFocus);
        for (ToolSurface surface : surfaces.values()) surface.close();
        editor.terminalController.workbench().close();
        for (JDialog dialog : java.util.List.copyOf(detached.values())) dialog.dispose();
        detached.clear(); dockTransitions.clear(); hiddenDetachedForFocusMode.clear();
    }

    void reattachAll() {
        for (var entry : java.util.List.copyOf(detached.entrySet())) {
            if (popupOnly(entry.getKey())) continue;
            JDialog dialog = entry.getValue(); reattach(entry.getKey(), surfaces.get(entry.getKey()), dialog); dialog.dispose();
        }
    }

    Map<String,Object> captureDockState(){
        var state=new java.util.HashMap<String,Object>(editor.workbenchDocks.snapshot());
        Tab bottom=Tab.DEBUG;for(var tab:presentations.keySet())if(tabs.getSelectedComponent()==presentations.get(tab))bottom=tab;
        int extent=editor.editorToolSplit.getHeight();state.put("ratio",extent<=0?.6:Math.max(.1,Math.min(.9,1.0-((Number)state.get("bottomHeight")).doubleValue()/extent)));
        state.put("selected",bottom.name());state.put("visible",isVisible());state.put("rightSelected","AGENT");return Map.copyOf(state);
    }
    private void restoreDockSelections(Map<String,Object> dock,boolean startup){
        if(dock==null)return;
        var state=new java.util.HashMap<String,Object>(dock);
        var terminal = editor.terminalController.workbench();
        if (startup || terminal.session() == null || terminal.popup() != null) state.put("bottomVisible", false);
        try {
            Tab selected = Tab.valueOf(String.valueOf(dock.get("selected")));
            if (selected == Tab.AGENT || selected == Tab.GIT) {
                state.putIfAbsent("rightSelected", selected.name());
                state.putIfAbsent("rightVisible", Boolean.TRUE.equals(dock.get("visible")));
            }
        } catch (IllegalArgumentException ignored) { }
        if ("GIT".equals(state.get("rightSelected")) || (startup && !agentToolsRequested)) state.put("rightVisible", false);
        if(!dock.containsKey("bottomHeight")&&dock.get("ratio") instanceof Number ratio&&Double.isFinite(ratio.doubleValue())&&ratio.doubleValue()>=.1&&ratio.doubleValue()<=.9){boolean legacyRight="AGENT".equals(dock.get("selected"))||"GIT".equals(dock.get("selected"));int extent=legacyRight?editor.workbenchDocks.getWidth():editor.editorToolSplit.getHeight();state.put(legacyRight?"rightWidth":"bottomHeight",(int)Math.round(extent*(1-ratio.doubleValue())));}
        editor.workbenchDocks.restore(state);
    }

    boolean ownsSourceControlPopup(Window window) { return window != null && window == detached.get(Tab.GIT); }
    void restoreWorkbench(Map<String,Object> dock){
        if(closed)return;String workspace=WorkbenchToolWindowPlacement.workspaceId(editor);var saved=new EnumMap<Tab,WorkbenchPlacementState.Entry>(Tab.class);
        for(Tab tab:TAB_ORDER){var entry=editor.workbenchPlacementState.get(workspace,surfaceType(tab),"panel");if(entry!=null)saved.put(tab,entry);}reattachAll();
        for(Tab tab:TAB_ORDER){var entry=saved.get(tab);if(!popupOnly(tab)&&entry!=null&&entry.mode()==WorkbenchPlacementState.Mode.DETACHED&&"primary".equals(entry.ownerWindowId()))detach(tab,surface(tab),true);}
        restoreDockSelections(dock,true);
    }

    private static void revealFocusedControl(javax.swing.JComponent component) {
        java.awt.Rectangle area = new java.awt.Rectangle(0, 0, component.getWidth(), component.getHeight());
        if (component instanceof javax.swing.text.JTextComponent text && !(component instanceof javax.swing.JTextField)) {
            try { var caret = text.modelToView2D(text.getCaretPosition()); if (caret != null) area = caret.getBounds(); }
            catch (javax.swing.text.BadLocationException ignored) { }
        } else if (component instanceof javax.swing.JTable table) {
            if (table.getRowCount() > 0 && table.getColumnCount() > 0) area = table.getCellRect(Math.max(0, table.getSelectedRow()), Math.max(0, table.getSelectedColumn()), true);
        } else if (component instanceof javax.swing.JList<?> list) {
            if (list.getModel().getSize() > 0) { var cell = list.getCellBounds(Math.max(0, list.getSelectedIndex()), Math.max(0, list.getSelectedIndex())); if (cell != null) area = cell; }
        } else if (component instanceof javax.swing.JTree tree && tree.getSelectionPath() != null) {
            var row = tree.getPathBounds(tree.getSelectionPath()); if (row != null) area = row;
        }
        ToolViewport.reveal(component, area);
    }

    interface ToolSurface {
        JPanel component();
        void refresh();
        default void refreshAppearance() { }
        default void focus() { }
        default void close() { }
    }


}
