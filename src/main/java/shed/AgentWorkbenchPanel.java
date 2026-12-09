package shed;

import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.*;

/** Independent conversations share reviewed workspace transactions, never an active prompt or mutable scope. */
final class AgentWorkbenchPanel implements ToolWindowHost.ToolSurface, AutoCloseable {
    private final JPanel panel = new JPanel(new BorderLayout());
    private final JTabbedPane tabs = new JTabbedPane(), conversations = new JTabbedPane();
    private final List<AgentSessionPanel> sessions = new ArrayList<>();
    private final AgentReviewPanel review;
    private LiveChangesPanel liveChanges;
    private AgentCliChatPanel chat;
    private java.awt.Component advanced;
    private JPanel chatViews;
    private java.awt.Component displayed;
    private java.util.function.Consumer<java.awt.Component> style=component->{};
    private final Supplier<AgentSessionPanel> factory;
    private final Supplier<Font> uiFont;
    private final Runnable dismissCompletion;
    private final JButton add = new JButton("New conversation"), remove = new JButton("Close conversation"), stopAll = new JButton("Stop all");
    private AgentSessionPanel reviewOwner;
    private boolean workspaceReview;
    private int nextConversation;
    private boolean closed;

    AgentWorkbenchPanel(Texteditor editor) {
        this(() -> new AgentSessionPanel(editor), owner -> {
            var root = owner == null || owner.boundRoot() == null ? editor.workspaceController.activeRoot() : owner.boundRoot();
            var storage = owner == null || owner.boundSessions() == null ? java.nio.file.Path.of(editor.configManager.getSessionDirectory()) : owner.boundSessions();
            return root == null ? null : new AgentReviewPanel.Scope(root, storage, editor.workspaceDocuments());
        }, editor.asyncJobService, editor::resolveUiFont, editor::resolveEditorFont, editor::stopAiCompletionRequests);
        review.onNavigate(location -> editor.showMessage(editor.openFileAtAsync(location.path().toFile(), location.line(), location.column(), "Agent change")));
        review.onApplied(editor::agentEditsApplied);
        liveChanges=new LiveChangesPanel(editor);tabs.addTab("Live changes",liveChanges.component());
        advanced=tabs.getComponentAt(0);chat=new AgentCliChatPanel(editor);
        style=component->{editor.editorUiController.applyUiTheme(component);editor.editorUiController.applyUiFont(component);};
        chatViews=new JPanel(new BorderLayout());panel.remove(tabs);tabs.removeAll();panel.add(chatViews);showChat();
    }

    AgentWorkbenchPanel(Supplier<AgentSessionPanel> factory, Function<AgentSessionPanel, AgentReviewPanel.Scope> reviewScope,
                        AsyncJobService jobs, Supplier<Font> uiFont, Supplier<Font> codeFont, Runnable dismissCompletion) {
        this.factory = factory; this.uiFont = uiFont; this.dismissCompletion = dismissCompletion;
        review = new AgentReviewPanel(jobs, () -> reviewScope.apply(workspaceReview ? null : reviewOwner == null ? current() : reviewOwner), uiFont, codeFont);
        conversations.setName("agent.conversations"); conversations.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add.setName("agent.newConversation"); remove.setName("agent.closeConversation"); stopAll.setName("agent.stopAll");
        add.setToolTipText("Create an independent conversation. Connect explicitly to start its OpenCode process.");
        remove.setToolTipText("Close this conversation and cancel its running action. Other conversations continue.");
        stopAll.setToolTipText("Stop all Assistant connections, command requests and pending inline suggestions.");
        add.setIcon(WorkbenchIcons.ADD);remove.setIcon(WorkbenchIcons.CLOSE);stopAll.setIcon(WorkbenchIcons.STOP);
        for(var button:List.of(add,remove,stopAll)){button.getAccessibleContext().setAccessibleName(button.getText());button.setText(null);}
        add.addActionListener(e -> newConversation()); remove.addActionListener(e -> closeConversation()); stopAll.addActionListener(e -> stopAll());
        var actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 6, 0)); actions.add(add); actions.add(remove); actions.add(stopAll);
        var scroll = new JScrollPane(actions, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED); scroll.setBorder(BorderFactory.createEmptyBorder());
        var assistant = new JPanel(new BorderLayout(4, 4)); assistant.add(scroll, BorderLayout.NORTH); assistant.add(conversations, BorderLayout.CENTER);
        tabs.addTab("Assistant", assistant); tabs.addTab("Review changes", review.component());
        tabs.addChangeListener(e -> refresh()); conversations.addChangeListener(e -> refresh());
        panel.add(tabs, BorderLayout.CENTER); newConversation(); refreshAppearance();
    }
    void observedSourceReady(){liveChanges.observedSourceReady();}
    EditorPane followedSource(FileBuffer buffer){return liveChanges==null?null:liveChanges.followedSource(buffer);}
    void pauseFollowing(){if(liveChanges!=null)liveChanges.pauseForHuman();}
    void retirePresentation(){if(liveChanges!=null)liveChanges.retirePresentation();}
    boolean selectObserved(java.nio.file.Path path){if(liveChanges==null||!liveChanges.selectObserved(path))return false;display(liveChanges.component(),"Changes");return true;}
    void decorateExplorer(FileTreePanel tree){if(liveChanges!=null)liveChanges.decorateExplorer(tree);}
    private AgentSessionPanel current() {
        int index = conversations.getSelectedIndex(); return index < 0 || index >= sessions.size() ? null : sessions.get(index);
    }
    private void newConversation() {
        if (closed || sessions.size() >= 8) return;
        AgentSessionPanel session = factory.get(); sessions.add(session);
        session.onReview(id -> { workspaceReview = false; reviewOwner = session; review.showProposal(id);if(chat==null)tabs.setSelectedIndex(1);display(review.component(),"Review changes"); });
        String title = "Conversation " + ++nextConversation;
        conversations.addTab(title, session.component());
        session.onActivity(working -> {
            int index = sessions.indexOf(session); if (closed || index < 0 || index >= conversations.getTabCount()) return;
            String caption = title + (working ? " · Working" : "");
            if (!caption.equals(conversations.getTitleAt(index))) conversations.setTitleAt(index, caption);
        });
        conversations.setSelectedComponent(session.component()); if(advanced!=null)display(advanced,"Advanced agent tools");else tabs.setSelectedIndex(0);
        add.setEnabled(sessions.size() < 8); refresh();
    }
    private void closeConversation() {
        if (closed) return;
        int index = conversations.getSelectedIndex(); if (index < 0) return;
        AgentSessionPanel session = sessions.remove(index); session.close(); conversations.removeTabAt(index);
        if (sessions.isEmpty()) newConversation();
        add.setEnabled(sessions.size() < 8); refresh();
    }
    private void stopAll() {
        if (closed) return;
        if(chat!=null)chat.stopRequests();sessions.forEach(AgentSessionPanel::stopRequests); dismissCompletion.run();
    }
    @Override public JPanel component() { return panel; }
    @Override public void focus() {
        if(chat!=null&&displayed==chat.component())chat.focus();
        else if(displayed==review.component())review.focus();
        else if(liveChanges!=null&&displayed==liveChanges.component())liveChanges.focus();
        else if (tabs.getSelectedIndex() == 1) review.focus();
        else if(tabs.getSelectedIndex()==2 && liveChanges!=null)liveChanges.focus();
        else { var session = current(); if (session != null) session.focus(); }
    }
    java.util.Map<String,Object> watch(String action,String name) {
        if(liveChanges==null)throw WorkspaceApiException.invalidRequest("Live changes unavailable");
        return liveChanges.command(action,name);
    }
    JComponent headerActions(){return chat==null?null:chat.headerActions();}
    private void display(java.awt.Component surface,String title){
        if(chatViews==null)return;
        displayed=surface;chatViews.removeAll();
        if(chat!=null){chat.headerActions().setVisible(surface==chat.component());var row=chat.headerActions().getParent();if(row!=null){row.revalidate();row.repaint();}}
        if(surface!=chat.component()){
            // One quiet header row: the way back, then the current view's name.
            var back=new JButton(WorkbenchIcons.PREVIOUS);back.setName("agent.backToChat");back.setToolTipText("Back to Chat");
            AccessibilitySupport.describe(back,"Back to Chat","Return to the conversation.");WorkbenchStyle.quiet(back);back.addActionListener(e->showChat());
            int size=WorkbenchStyle.px(28);back.setPreferredSize(new java.awt.Dimension(size,size));
            var heading=new JLabel(title);heading.setFont(uiFont.get().deriveFont(Font.BOLD));
            var header=new JPanel(new BorderLayout(WorkbenchStyle.px(6),0));header.add(back,BorderLayout.WEST);header.add(heading);
            var line=javax.swing.UIManager.getColor("shed.border");
            header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,line==null?heading.getForeground():line),
                BorderFactory.createEmptyBorder(WorkbenchStyle.px(4),WorkbenchStyle.px(6),WorkbenchStyle.px(4),WorkbenchStyle.px(10))));
            chatViews.add(header,BorderLayout.NORTH);
        }
        chatViews.add(surface);style.accept(chatViews);chatViews.revalidate();chatViews.repaint();
    }
    void showLiveChanges(){if(liveChanges!=null){display(liveChanges.component(),"Changes");liveChanges.refresh();}}
    void showReview() { if(!workspaceReview)reviewOwner = current();if(chat==null)tabs.setSelectedIndex(1);display(review.component(),"Review changes"); review.refresh(); }
    void showReview(String proposal) { workspaceReview = true; reviewOwner = null;if(chat==null)tabs.setSelectedIndex(1);display(review.component(),"Review changes"); review.showProposal(proposal); }
    void showChat(){if(chat!=null){display(chat.component(),"Chat");chat.focus();}else tabs.setSelectedIndex(0);}
    boolean hasChat(){return chat!=null;}
    boolean addSelection(AgentCliChatPanel.SelectionContext context){return chat!=null&&chat.addSelection(context);}
    void showAction(AgentAction action) { var current = current(); if (current != null) current.prepare(action); if(advanced!=null)display(advanced,"Advanced agent tools");else tabs.setSelectedIndex(0); }
    @Override public void refresh() {
        if (closed) return;
        if(chat!=null){if(displayed==chat.component())chat.refresh();else if(liveChanges!=null&&displayed==liveChanges.component())liveChanges.refresh();else if(displayed==review.component())review.refresh();else{var session=current();if(session!=null)session.refresh();}return;}
        else if (tabs.getSelectedIndex() == 0||tabs.getSelectedComponent()==advanced) { var current = current(); if (current != null) current.refresh(); }
        else if(tabs.getSelectedIndex()==2 && liveChanges!=null)liveChanges.refresh();
        else review.refresh();
    }
    @Override public void refreshAppearance() {
        tabs.setFont(uiFont.get()); conversations.setFont(uiFont.get());
        for (JButton button : List.of(add, remove, stopAll)) { button.setFont(uiFont.get()); WorkbenchStyle.quiet(button); button.setPreferredSize(null);
            var size = button.getPreferredSize(); button.setPreferredSize(new java.awt.Dimension(size.width, Math.max(size.height, WorkbenchStyle.px(40)))); }
        if(liveChanges!=null)liveChanges.refreshAppearance();if(chat!=null)chat.refreshAppearance();
        sessions.forEach(AgentSessionPanel::refreshAppearance); review.refreshAppearance();
    }
    @Override public void close() { if (closed) return; closed = true;if(chat!=null)chat.close(); if(liveChanges!=null)liveChanges.close();review.close(); sessions.forEach(AgentSessionPanel::close); }
}
