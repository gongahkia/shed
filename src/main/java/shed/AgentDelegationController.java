package shed;

import java.nio.file.Path;
import java.util.*;
import javax.swing.*;

/** Window-scoped consent and presentation for one bounded, explicitly approved session. */
final class AgentDelegationController implements AutoCloseable {
    final AgentDelegation lease=new AgentDelegation();
    private final Texteditor editor;
    private final javax.swing.Timer timer;
    private volatile AgentEditorOwnership ownership;
    private AgentPrompt approval;
    private Path root;
    private long generation;
    private Runnable onActive=()->{},onEnd=()->{};
    private boolean closed,handedBack;
    private volatile JComponent chatSurface;
    private String launchDescription="External CLI; Shed does not own its process.";
    private Set<AgentUiPermission> uiPermissions=Set.of();
    private final Map<String,Integer> uiActivity=new LinkedHashMap<>();
    /** Last approved permissions per project for this window's session; never persisted. */
    private final Map<Path,Set<AgentUiPermission>> rememberedPermissions=new HashMap<>();
    void uiCompleted(String operation){if(ownsEditor()&&uiActivity.size()<24)uiActivity.merge(operation,1,Integer::sum);}
    String uiSummary(){if(uiActivity.isEmpty())return "";return "Shed UI interactions: "+uiActivity.entrySet().stream().map(e->e.getKey()+" "+e.getValue()).collect(java.util.stream.Collectors.joining(", "));}
    boolean uiAllowed(AgentUiPermission permission){
        if(!lease.approvalRequired())return permission==AgentUiPermission.NAVIGATE;
        return ownership!=null&&validProject()&&lease.allowed(lease.id())&&uiPermissions.contains(permission);
    }
    void launchDescription(String value){launchDescription=value;}
    AgentDelegationController(Texteditor editor) {
        this.editor=editor;timer=new javax.swing.Timer(100,e->tick());
    }
    boolean ownsEditor(){return ownership!=null;}
    boolean allowsBridge(String id){return lease.allowed(id)&&(chatSurface==null||ownership!=null);}
    boolean allowsChatNavigationFrom(java.awt.Component focused){return chatSurface!=null&&ownership!=null&&lease.allowed(lease.id())&&ownership.allowsChatNavigationFrom(focused);}
    void requireApproval(){lease.requireApproval();}
    Map<String,Object> command(String action,String id,String agent,String task) {
        if(closed)throw EditorMetadata.failure(WorkspaceApiException.Code.APP_SHUTTING_DOWN);
        switch(action) {
            case "request" -> {
                if(lease.request(id,agent,task)) {
                    root=editor.workspaceController.activeRoot();generation=editor.workspaceRoots.generation();handedBack=false;uiActivity.clear();
                    timer.start();SwingUtilities.invokeLater(()->ask(id));
                }
            }
            case "status" -> {}
            case "finish" -> { lease.finish(id,task);handBack(); }
            default -> throw WorkspaceApiException.invalidRequest("Unknown delegation action");
        }
        return lease.status(id);
    }
    void whenActive(Runnable active,Runnable ended){onActive=active;onEnd=ended;}
    void chatTurn(String id,String agent,String task,JComponent surface,Runnable ready,Runnable ended) {
        if(!editor.canDelegateWindow())throw WorkspaceApiException.invalidRequest("Save unsaved buffers and finish pending saves before sending.");
        if(lease.id().equals(id)&&lease.allowed(id)&&lease.state().equals("active")) {
            if(chatSurface!=surface||!validProject()||ownership!=null)throw EditorMetadata.failure(WorkspaceApiException.Code.BUSY);
            onActive=ready;onEnd=ended;
            ownership=new AgentEditorOwnership(editor.getRootPane(),()->List.copyOf(editor.editorPanes),lease.agent(),this::takeBack,chatSurface);
            ownership.enableAgentMenus();
            editor.toolWindowHost.watchAgentChanges("follow",agent);ready.run();return;
        }
        if(lease.running())throw EditorMetadata.failure(WorkspaceApiException.Code.BUSY);
        chatSurface=surface;whenActive(ready,ended);launchDescription="Local CLI chat; the conversation remains available while the agent works.";
        command("request",id,agent,task);
    }
    void chatTurnDone(String id) {
        if(!lease.id().equals(id)||chatSurface==null)return;
        if(ownership!=null){ownership.close();ownership=null;}AgentWorkbenchUi.retire(editor);editor.terminalController.revokeDelegatedRequests(lease.id());editor.clearAgentActivity();
        editor.toolWindowHost.watchAgentChanges("pause",lease.agent());editor.toolWindowHost.watchAgentChanges("refresh",lease.agent());
        onActive=()->{};editor.showMessage(lease.agent()+" replied · ready for your next message.");
    }
    private void ask(String id) {
        if(closed||!lease.id().equals(id)||!lease.state().equals("awaiting-approval"))return;
        if(root==null||!editor.canDelegateWindow()){lease.revoke("rejected");handBack();editor.showMessage("Finish pending saves and resolve unsaved buffers or reload prompts before delegating control.");return;}
        var permissions=new EnumMap<AgentUiPermission,JCheckBox>(AgentUiPermission.class);
        var remembered=rememberedPermissions.get(root);
        var choices=new JPanel();choices.setLayout(new BoxLayout(choices,BoxLayout.Y_AXIS));choices.setName("agent.approval.permissions");
        for(var permission:AgentUiPermission.values()){
            boolean on=permission==AgentUiPermission.NAVIGATE||(remembered==null?permission!=AgentUiPermission.SYSTEM_CLIPBOARD:remembered.contains(permission));
            var option=new JCheckBox(permission.label,on);
            option.setName("agent.approval.permission."+permission.name().toLowerCase(Locale.ROOT));
            if(permission==AgentUiPermission.NAVIGATE)option.setEnabled(false);
            option.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
            permissions.put(permission,option);choices.add(option);
        }
        var body=new JPanel(new java.awt.BorderLayout(0,WorkbenchStyle.px(8)));
        if(chatSurface==null&&!lease.task().isBlank()){
            // An external CLI's task is new to the human; a chat turn's task is the message they just sent.
            var task=new JTextArea(lease.task(),3,40);task.setName("agent.approval.task");task.setEditable(false);task.setLineWrap(true);task.setWrapStyleWord(true);task.setCaretPosition(0);
            var font=UIManager.getFont("Label.font");if(font!=null)task.setFont(font);
            var scroll=new JScrollPane(task);scroll.setBorder(new WorkbenchStyle.FieldBorder());body.add(scroll,java.awt.BorderLayout.NORTH);
        }
        body.add(choices,java.awt.BorderLayout.CENTER);
        var folder=root.getFileName()==null?root.toString():root.getFileName().toString();
        var prompt=new AgentPrompt(editor,"agent.approval","Delegate control to "+lease.agent()+"?","Let "+lease.agent()+" work in this window?","Allow Control",false)
            .detail(folder+" · up to 8 minutes"+(remembered==null?"":" · your last choices for this project"))
            .body(body)
            .note("Editor input pauses while the agent works; Take Back Control returns it at any time. "+launchDescription+" The CLI keeps its own file permissions; project tools run with normal system permissions.");
        approval=prompt;
        prompt.onCancel(()->{approval=null;if(!lease.id().equals(id)||!lease.state().equals("awaiting-approval"))return;lease.revoke("rejected");handBack();});
        prompt.onPrimary(()->{
            approval=null;
            if(!lease.id().equals(id)||!lease.state().equals("awaiting-approval"))return null;
            if(!validProject()||!editor.canDelegateWindow()){lease.revoke("rejected");handBack();return null;}
            editor.stopAiCompletionRequests();
            var selected=EnumSet.noneOf(AgentUiPermission.class);permissions.forEach((permission,option)->{if(option.isSelected())selected.add(permission);});uiPermissions=Set.copyOf(selected);
            rememberedPermissions.put(root,Set.copyOf(selected));
            lease.approve(id);
            ownership=new AgentEditorOwnership(editor.getRootPane(),()->List.copyOf(editor.editorPanes),lease.agent(),this::takeBack,chatSurface);
            ownership.enableAgentMenus();
            editor.toolWindowHost.watchAgentChanges("session-start",lease.agent());if(chatSurface==null)editor.hideToolWindow();
            return null;
        });
        prompt.open(chatSurface,500,chatSurface==null?440:360);
    }
    private boolean validProject(){return Objects.equals(root,editor.workspaceController.activeRoot())&&generation==editor.workspaceRoots.generation();}
    private void tick() {
        if(!validProject())lease.revoke("cancelled");
        String state=lease.state();
        if(state.equals("preparing")) {
            var watch=editor.toolWindowHost.watchAgentChanges("state",lease.agent());
            if(watch.get("error") instanceof String error&&!error.isEmpty())lease.revoke("failed");
            else if(editor.visualAttachmentFailed())lease.revoke("failed");
            else if(editor.visualAttachment()!=null&&Boolean.TRUE.equals(watch.get("ready"))){lease.activate(lease.id());editor.showMessage(lease.agent()+" has control · Take Back Control to return to editing.");try{onActive.run();}catch(RuntimeException failure){lease.revoke("failed");editor.showMessage("Agent task could not start; control returned to you.");}}
        }
        if(ownership!=null)ownership.refresh();
        if(!lease.running())handBack();
    }
    void finishTask(String id,String summary,boolean succeeded){lease.finish(id,summary,succeeded);handBack();}
    void takeBack(){lease.revoke("cancelled");handBack();}
    private void disposeApproval(){if(approval!=null){var dialog=approval;approval=null;dialog.dispose();}}
    private void handBack() {
        timer.stop();disposeApproval();
        boolean chat=chatSurface!=null;chatSurface=null;
        boolean worked=ownership!=null;
        if(ownership!=null){ownership.close();ownership=null;}
        if(handedBack)return;handedBack=true;
        uiPermissions=Set.of();AgentWorkbenchUi.retire(editor);editor.terminalController.revokeDelegatedRequests(lease.id());
        try{onEnd.run();}finally{onActive=()->{};onEnd=()->{};launchDescription="External CLI; Shed does not own its process.";}
        editor.clearAgentActivity();
        if(worked&&!closed){editor.toolWindowHost.watchAgentChanges("pause",lease.agent());editor.toolWindowHost.watchAgentChanges("refresh",lease.agent());}
        if(worked&&!closed&&!chat){editor.toolWindowHost.showAgentChanges();editor.showMessage(lease.agent()+" · "+lease.state()+" · control returned to you. Changes are available for review.");
            var status=lease.status(lease.id());if(status.get("summary") instanceof String summary&&!summary.isBlank()){String report=summary+(uiSummary().isEmpty()?"":"\n\n"+uiSummary());String agent=lease.agent();
                // Read-only report with Copy Details; the summary is the agent's own account, so the title says so.
                SwingUtilities.invokeLater(()->{if(!closed)ShedInformationDialog.showFor(editor,agent+" summary (agent-reported)",report);});}}
    }
    @Override public void close(){closed=true;lease.revoke("cancelled");handBack();}
}
