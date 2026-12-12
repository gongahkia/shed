package shed;

import java.nio.file.Path;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** Command requests use explicit session tool consent, or their existing individual review. */
final class AgentTerminalRequests implements AutoCloseable {
    private final Texteditor editor;
    private final Map<String,Request> requests=new LinkedHashMap<>();
    private static final class Request {
        final String owner,id,agent,body;final Path root;final long generation;final AgentCommandPlan plan;final BooleanSupplier authorized;
        String session;
        String state="awaiting-approval",output="",error="";int job=-1;JDialog dialog;javax.swing.Timer expiry;boolean allowed;
        /** Each command's whole kept output, for shed ctl terminal-output. */
        final List<String> full=Collections.synchronizedList(new ArrayList<>());
        Request(String owner,String id,String agent,String body,Path root,long generation,AgentCommandPlan plan,BooleanSupplier authorized){this.owner=owner;this.id=id;this.agent=agent;this.body=body;this.root=root;this.generation=generation;this.plan=plan;this.authorized=authorized;}
        Map<String,Object> snapshot(){return Map.of("requestId",id,"agent",agent,"state",state,"result",boundedResult(output),"error",error);}
    }
    static Object boundedResult(String text){
        if(text.isEmpty())return Map.of();
        var result=MiniJson.asObject(MiniJson.parseStrict(text));var entries=MiniJson.asArray(result.get("results"));
        var bounded=new ArrayList<Map<String,Object>>();
        for(var value:entries){
            var entry=new LinkedHashMap<>(MiniJson.asObject(value));String output=Objects.toString(entry.get("output"),"");
            String error=Objects.toString(entry.get("error"),"");if(error.length()>512)entry.put("error",error.substring(0,512));
            int budget=output.length();
            while(MiniJson.stringify(entry).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>4096&&budget>64){
                budget=budget*3/4;entry.put("output",AgentCommandPlan.shorten(output,budget));
            }
            bounded.add(entry);
        }
        return Map.of("approved",true,"results",bounded);
    }
    private AgentCommandAllowList allowList;
    AgentTerminalRequests(Texteditor editor){this.editor=editor;}
    AgentCommandAllowList allowList(){
        if(allowList==null)allowList=new AgentCommandAllowList(Path.of(editor.configManager.getShedDirectoryPath(),"agent-command-allowlist.json"));
        return allowList;
    }
    static final int OUTPUT_PAGE=16_000;
    /** One page of a finished command's kept output: {"command":n,"offset":o,"limit":l} or {"command":n,"tail":l}. */
    static Map<String,Object> outputPage(List<String> outputs,String body){
        var args=MiniJson.asObject(MiniJson.parseStrict(body.isEmpty()?"{}":body));
        if(args==null||!Set.of("command","offset","limit","tail").containsAll(args.keySet()))throw fail("Invalid output request");
        long command=number(args.get("command"),1),offset=number(args.get("offset"),0),limit=number(args.get("limit"),OUTPUT_PAGE),tail=number(args.get("tail"),-1);
        if(command<1||command>outputs.size())throw fail(outputs.isEmpty()?"No output yet; wait until the command finishes":"Choose a command from 1 to "+outputs.size());
        if(offset<0||limit<1||limit>OUTPUT_PAGE||tail==0||tail>OUTPUT_PAGE||tail>0&&args.containsKey("offset"))throw fail("Invalid output range");
        String text=outputs.get((int)command-1);
        int start=tail>0?Math.max(0,text.length()-(int)tail):(int)Math.min(offset,text.length());
        if(start>0&&start<text.length()&&Character.isLowSurrogate(text.charAt(start)))start++;
        int end=tail>0?text.length():(int)Math.min(text.length(),start+limit);
        if(end<text.length()&&end>start&&Character.isHighSurrogate(text.charAt(end-1)))end--;
        var page=new LinkedHashMap<String,Object>();page.put("command",command);page.put("total",(long)text.length());page.put("offset",(long)start);page.put("text",text.substring(start,end));
        if(end<text.length())page.put("next",(long)end);
        return page;
    }
    private static long number(Object value,long fallback){if(value==null)return fallback;if(value instanceof Long n)return n;throw fail("Invalid output request");}
    Map<String,Object> action(String owner,String action,String id,String agent,String body,BooleanSupplier authorized){
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Command requests belong on the EDT");
        if(!id.matches("[A-Za-z0-9_-]{1,64}"))throw fail("Invalid terminal request ID");
        var existing=requests.get(id);
        if(action.equals("request")){
            if(agent.isBlank()||agent.length()>40||agent.codePoints().anyMatch(Character::isISOControl)||body.length()>24000)throw fail("Invalid terminal request");
            if(existing!=null){if(!existing.owner.equals(owner)||!existing.body.equals(body)||!existing.agent.equals(agent))throw fail("Terminal request ID is already used");return existing.snapshot();}
            if(requests.values().stream().anyMatch(r->r.state.equals("running")||r.state.equals("awaiting-approval")))throw new WorkspaceApiException(WorkspaceApiException.Code.BUSY,"A terminal command request is already active");
            while(requests.size()>=8)requests.remove(requests.keySet().iterator().next());
            Path root=editor.workspaceController.activeRoot();if(root==null)throw fail("Select a workspace folder first");
            var plan=AgentCommandPlan.requested(body,editor.workspaceQueries(root,AgentPolicy.readOnly()));if(plan==null)throw fail("A command plan is required");
            var request=new Request(owner,id,agent,body,root,editor.workspaceRoots.generation(),plan,authorized);if(editor.agentOwnsEditor()&&editor.agentDelegation().uiAllowed(AgentUiPermission.TOOLS))request.session=editor.agentDelegation().lease.id();requests.put(id,request);
            SwingUtilities.invokeLater(()->review(request));return request.snapshot();
        }
        if(existing==null||!existing.owner.equals(owner))throw fail("Terminal request is unavailable");
        if(action.equals("output")){
            if(existing.state.equals("running")||existing.state.equals("awaiting-approval"))throw fail("The command is still running; read its output when it finishes");
            List<String> outputs;synchronized(existing.full){outputs=List.copyOf(existing.full);}
            return Map.of("requestId",existing.id,"agent",existing.agent,"state",existing.state,"result",outputPage(outputs,body),"error",existing.error);
        }
        if(action.equals("cancel"))cancel(existing,"Cancelled by agent");else if(!action.equals("status"))throw fail("Unknown terminal action");
        return existing.snapshot();
    }
    private boolean current(Request request){return request.authorized.getAsBoolean()&&!editor.closingDown&&request.generation==editor.workspaceRoots.generation()&&request.root.equals(editor.workspaceController.activeRoot());}
    private void review(Request request){
        if(!request.state.equals("awaiting-approval"))return;
        if(!current(request)){cancel(request,"Workspace or authorization changed");return;}
        // Commands the person allowed earlier for this project run without asking again, still typed in view.
        if(allowList().allows(request.root,request.plan)){request.allowed=true;editor.showMessage(request.agent+" is running an allowed command");run(request);return;}
        if(editor.agentOwnsEditor()){if(editor.agentDelegation().uiAllowed(AgentUiPermission.TOOLS)){run(request);return;}cancel(request,"Project tool permission was not approved");return;}
        var details=new JTextArea(request.plan.describe());details.setName("agent.terminal.plan");details.setEditable(false);details.setLineWrap(true);details.setWrapStyleWord(true);details.setRows(12);details.setColumns(64);details.setFont(editor.resolveEditorFont());details.setCaretPosition(0);
        var scroll=new JScrollPane(details);scroll.setBorder(new WorkbenchStyle.FieldBorder());
        var always=new JCheckBox("Always allow "+(request.plan.commands().size()==1?"this command":"these commands")+" in this project");always.setName("agent.terminal.always");
        always.setToolTipText("Runs exactly the same command in the same folder without asking again. Manage the list with Allowed Agent Commands.");
        var body=new JPanel(new java.awt.BorderLayout(0,WorkbenchStyle.px(8)));body.setOpaque(false);body.add(scroll,java.awt.BorderLayout.CENTER);body.add(always,java.awt.BorderLayout.SOUTH);
        var prompt=new AgentPrompt(editor,"agent.terminal.approval",request.agent+" requests terminal commands","Run "+request.agent+"'s terminal commands?","Run once",false)
            .detail((request.root.getFileName()==null?request.root.toString():request.root.getFileName().toString())+" · expires in 1 minute")
            .body(body)
            .note("Commands are typed visibly into a normal Shed terminal. Typing in that terminal takes control back.")
            .consequential().cancelLabel("Reject");
        request.dialog=prompt;
        prompt.onCancel(()->{request.dialog=null;if(!request.state.equals("awaiting-approval"))return;if(request.expiry!=null){request.expiry.stop();request.expiry=null;}request.state="rejected";request.error="Commands were not approved";});
        prompt.onPrimary(()->{
            request.dialog=null;if(request.expiry!=null){request.expiry.stop();request.expiry=null;}
            if(!request.state.equals("awaiting-approval"))return null;
            if(always.isSelected()&&current(request)){
                try{allowList().add(request.root,request.plan.commands().stream().map(c->AgentCommandAllowList.entry(request.root,c)).toList());}
                catch(java.io.IOException failure){return failure.getMessage()==null?"Could not save the allowed commands":failure.getMessage();}
            }
            if(current(request))run(request);else{request.state="rejected";request.error="Workspace or authorization changed";}
            return null;
        });
        request.expiry=new javax.swing.Timer(60000,event->cancel(request,"Approval expired"));request.expiry.setRepeats(false);request.expiry.start();
        prompt.open(editor,640,460);
    }
    private void run(Request request){
        request.state="running";
        request.job=editor.asyncJobService.submitLongRunning("Agent terminal commands",token->{
            if(!request.authorized.getAsBoolean())throw new java.util.concurrent.CancellationException();
            var policy=new AgentPolicy(Set.of(AgentPolicy.Capability.READ,AgentPolicy.Capability.RUN_HEADLESS,AgentPolicy.Capability.RUN_INTERACTIVE,AgentPolicy.Capability.OPEN_UI),List.of(),List.of("**/*.env","**/*.env.*"),false);
            var queries=editor.workspaceQueries(request.root,policy);
            return request.plan.execute(queries,token,(agent,command,cancel)->{
                if(!request.authorized.getAsBoolean())throw new java.util.concurrent.CancellationException();
                var result=editor.runAgentCommand(agent,command,cancel);
                request.full.add(result.stderr==null||result.stderr.isEmpty()?result.stdout:result.stdout+"\n[stderr]\n"+result.stderr);
                return result;
            },request.agent);
        },(job,result,error)->{
            if(!request.state.equals("running"))return;
            request.state=job.getStatus()==AsyncJobService.Status.CANCELLED?"cancelled":error==null?"completed":"failed";
            request.output=result==null?"":result;request.error=error==null?"":Objects.toString(error.getMessage(),"Command failed");
            if(request.error.length()>1024)request.error=request.error.substring(0,1024);
        });
    }
    private void disposeReview(Request request){if(request.expiry!=null){request.expiry.stop();request.expiry=null;}if(request.dialog!=null){var dialog=request.dialog;request.dialog=null;dialog.dispose();}}
    private void cancel(Request request,String reason){if(!request.state.equals("running")&&!request.state.equals("awaiting-approval"))return;request.state="cancelled";request.error=reason;disposeReview(request);if(request.job>=0)editor.asyncJobService.cancel(request.job);}
    void revokeDelegated(String session){for(var request:List.copyOf(requests.values()))if(session.equals(request.session))cancel(request,"Project session ended");}
    void revoke(String owner){for(var request:List.copyOf(requests.values()))if(request.owner.equals(owner)){cancel(request,"Terminal authorization revoked");requests.remove(request.id);}}
    public void close(){for(var request:requests.values())cancel(request,"Shed is closing");requests.clear();}
    private static WorkspaceApiException fail(String text){return new WorkspaceApiException(WorkspaceApiException.Code.INVALID_REQUEST,text);}
}
