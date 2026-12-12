package shed;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Small human/script frontend to the existing explicitly authorized editor-control attachment. */
final class ShedControlCli {
    private ShedControlCli() { }
    static int run(String[] args, InputStream input, OutputStream output, OutputStream errors) {
        var out = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8), true);
        boolean mutationSent = false;
        try {
            var options = new LinkedHashMap<String,String>(); String command = null, path = null; var gitArgs = new ArrayList<String>();
            for (int i=1;i<args.length;i++) {
                String arg=args[i];
                if (arg.equals("--json")) continue;
                // shed ctl allowed add|remove [--directory D] -- <words>: everything after -- is the command's own words.
                if (arg.equals("--") && command != null && command.equals("allowed") && path != null) { for (int j=i+1;j<args.length;j++) gitArgs.add(args[j]); break; }
                if (arg.startsWith("--")) {
                    if (!Set.of("--connect","--credential","--offset","--limit","--start","--end","--revision","--document","--text-file","--request-id","--session-id","--agent","--phase","--completed","--total","--changes-file","--commands-file","--output","--kind","--status","--ranges","--focus","--sha256","--timeout-ms","--delegation","--task-file","--ui-revision","--args-file","--steps-file","--axis","--unit","--amount","--mode","--key","--index","--value-file","--command","--tail","--include","--side","--staged","--path","--directory","--server","--server-args","--exclude","--match-case","--line","--column").contains(arg)
                            || ++i==args.length || options.putIfAbsent(arg,args[i])!=null) throw new IllegalArgumentException();
                } else if(command==null) command=arg;
                else if(path==null) path=arg;
                else if(command.equals("set")&&!options.containsKey("--value")) options.put("--value",arg); // shed ctl set <key> <value>
                else if(Set.of("git","tests","allowed","workspace","language").contains(command)) gitArgs.add(arg); // shed ctl git <stage|unstage|commit|branch|switch|fetch|pull|push|conflicts|resolve|continue|log|diff|show> [arguments]
                else throw new IllegalArgumentException();
            }
            if(command==null) throw new IllegalArgumentException();
            if(command.equals("shed-only-check")){
                // Claude Code's PreToolUse hook in Shed-only mode: exit 0 lets a shed ctl call through, exit 2 refuses anything else.
                if(path!=null||!options.isEmpty())throw new IllegalArgumentException();
                byte[] payload=input.readNBytes(1_048_577);
                String requested=null;try{if(payload.length<=1_048_576)requested=ShedOnlyCheck.command(new String(payload,StandardCharsets.UTF_8));}catch(RuntimeException unreadable){requested=null;}
                if(requested!=null&&ShedOnlyCheck.allowed(requested))return 0;
                var refusal=new PrintWriter(new OutputStreamWriter(errors,StandardCharsets.UTF_8),true);refusal.println(ShedOnlyCheck.REFUSED);return 2;
            }
            if(command.equals("set")&&(path==null||!options.containsKey("--value"))) throw new IllegalArgumentException();
            if((command.equals("definition")||command.equals("references"))&&(path!=null||options.containsKey("--line")!=options.containsKey("--column")))throw new IllegalArgumentException();
            if(command.equals("search")||command.equals("files")){var copy=new LinkedHashMap<>(options);copy.keySet().removeAll(Set.of("--connect","--credential","--agent"));ShedWorkbenchCli.findValue(command,path,copy);}
            if(command.equals("tests"))options.put("--value",MiniJson.stringify(ShedWorkbenchCli.testsValue(path,gitArgs)));
            if(Set.of("allowed","workspace","quit","language").contains(command)){
                String directory=options.remove("--directory"),server=options.remove("--server"),serverArgs=options.remove("--server-args");
                options.put("--value",MiniJson.stringify(ShedWorkbenchCli.adminValue(command,path,gitArgs,directory,server,serverArgs)));
            }
            if(command.equals("git")){
                if(path==null)throw new IllegalArgumentException();
                String side=options.remove("--side"),staged=options.remove("--staged"),only=options.remove("--path");
                // shed ctl git resolve <path> --side ours|theirs|file; git log [count]; git diff [<from> [<to>]] [--staged true] [--path <path>]; git show <revision>
                var value=switch(path){
                    case "resolve"->ShedWorkbenchCli.resolveValue(gitArgs,side);
                    case "log"->ShedWorkbenchCli.logValue(gitArgs);
                    case "diff"->ShedWorkbenchCli.diffValue(gitArgs,staged,only);
                    default->ShedWorkbenchCli.gitValue(path,gitArgs);
                };
                if(side!=null&&!path.equals("resolve")||(staged!=null||only!=null)&&!path.equals("diff"))throw new IllegalArgumentException();
                options.put("--value",MiniJson.stringify(value));
            }
            String window=System.getenv(TerminalAgentAccess.WINDOW);
            if(command.equals("help")){if(path!=null||!options.isEmpty())throw new IllegalArgumentException();out.print(window==null||window.isBlank()?HELP:AgentTaskInstructions.terminalHelp());out.flush();return 0;}
            String endpoint=options.remove("--connect");
            if(endpoint==null) endpoint=System.getenv("SHED_CONTROL");
            // In one of Shed's own terminals, SHED_WINDOW names that window's control attachment and any approved session.
            Path windowPointer=(endpoint==null||endpoint.isBlank())&&window!=null&&!window.isBlank()?Path.of(window):null;
            if(windowPointer!=null){
                try{endpoint=TerminalAgentAccess.descriptor(windowPointer).toString();}
                catch(IOException|RuntimeException unavailable){out.println(WorkspaceRpc.error("ctl",-32000,"This Shed window is not accepting agents yet",Map.of("code","UNAVAILABLE","outcome","rejected","hint","Open a project in Shed, check that Settings > Agents in the terminal can ask for control is on, then open a new terminal.")));return 69;}
            }
            if(endpoint==null || endpoint.isBlank()) throw new IllegalArgumentException();
            if(command.equals("attach")) return attach(Path.of(endpoint),windowPointer,path,options,input,out);
            Path descriptor=Path.of(endpoint); var identity=WorkspaceStatusAttachment.Descriptor.read(descriptor);
            String key=options.remove("--credential");
            Path credential=key==null?descriptor.resolveSibling("status-"+identity.attachmentId()+".key"):Path.of(key);
            try(var client=WorkspaceBridgeClient.control(descriptor,credential)) {
                String delegation=options.remove("--delegation");if(delegation==null)delegation=System.getenv("SHED_DELEGATION");
                String windowSession=windowPointer==null?null:windowSession(windowPointer);if(delegation==null)delegation=windowSession;client.delegation(delegation);
                if(windowSession!=null&&Set.of("session-status","session-finish").contains(command))options.putIfAbsent("--request-id",windowSession);
                if(ShedWorkbenchCli.COMMANDS.contains(command)){mutationSent=!ShedWorkbenchCli.readonly(command);String session=delegation;
                    // A connection takes a bounded number of requests; long waits reconnect with the same session.
                    ShedWorkbenchCli.Reconnect reopen=()->{var fresh=WorkspaceBridgeClient.control(descriptor,credential);fresh.delegation(session);return fresh;};
                    return ShedWorkbenchCli.run(client,reopen,identity,command,path,options,input,out);}
                if(Set.of("session-request","session-status","session-finish").contains(command)) {
                    if(path!=null)throw new IllegalArgumentException();String id=required(options,"--request-id"),agent="",task="";
                    if(command.equals("session-request")) { agent=required(options,"--agent");String file=required(options,"--task-file");task=WorkspaceFrames.decode(file.equals("-")?input.readNBytes(4097):boundedFile(Path.of(file),4096)); }
                    if(command.equals("session-finish") && options.containsKey("--task-file")){String file=required(options,"--task-file");task=WorkspaceFrames.decode(file.equals("-")?input.readNBytes(4097):boundedFile(Path.of(file),4096));}
                    if(!id.matches("[A-Za-z0-9_-]{1,64}")||!options.isEmpty())throw new IllegalArgumentException();
                    mutationSent=!command.equals("session-status");
                    if(command.equals("session-finish")&&windowPointer!=null&&id.equals(windowSession)){
                        int status=emit(client.exchange(request("editor/delegation",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"action","finish","requestId",id,"agent",agent,"task",task))),out);
                        if(status==0)Files.deleteIfExists(TerminalAgentAccess.delegationFile(windowPointer));return status;
                    }
                    return emit(client.exchange(request("editor/delegation",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"action",command.substring(8),"requestId",id,"agent",agent,"task",task))),out);
                }
                if (command.equals("sync")) {
                    if (path == null) throw new IllegalArgumentException();
                    String hash = required(options,"--sha256"); long timeout = number(options,"--timeout-ms",2500);
                    if (!hash.matches("[a-fA-F0-9]{64}") || timeout < 50 || timeout > 3000 || !options.isEmpty()) throw new IllegalArgumentException();
                    return emit(client.exchange(request("editor/source/sync",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),
                        "windowId",identity.windowId(),"projectId",identity.projectId(),"path",path,"sha256",hash,"timeoutMs",timeout))),out);
                }
                if(command.equals("state")) {
                    if(path!=null || !options.isEmpty()) throw new IllegalArgumentException();
                    return emit(client.exchange(client.navigationContextRequest()),out);
                }
                if(Set.of("terminal-run","terminal-status","terminal-cancel","terminal-output").contains(command)){
                    if(path!=null)throw new IllegalArgumentException();
                    String id=options.remove("--request-id"),agent="",body="";
                    String action=switch(command){case "terminal-run"->"request";case "terminal-status"->"status";case "terminal-output"->"output";default->"cancel";};
                    if(action.equals("output")){
                        // shed ctl terminal-output --request-id ID [--command N] [--offset N --limit N | --tail N]: the whole output of a finished command, a page at a time.
                        var page=new LinkedHashMap<String,Object>();
                        for(String flag:List.of("--command","--offset","--limit","--tail")){String value=options.remove(flag);if(value!=null)page.put(flag.substring(2),Long.parseLong(value));}
                        body=MiniJson.stringify(page);
                    }
                    if(action.equals("request")){
                        String file=required(options,"--commands-file");byte[] bytes=file.equals("-")?input.readNBytes(24001):boundedFile(Path.of(file),24000);if(bytes.length>24000)throw new IllegalArgumentException();
                        body=WorkspaceFrames.decode(bytes);MiniJson.parseStrict(body);agent=options.remove("--agent");if(agent==null)agent="Agent";if(id==null)id=UUID.randomUUID().toString();
                    }
                    if(id==null||!id.matches("[A-Za-z0-9_-]{1,64}")||!options.isEmpty())throw new IllegalArgumentException();
                    mutationSent=!action.equals("status")&&!action.equals("output");
                    var terminalRequest=request("editor/terminal",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"action",action,"requestId",id,"agent",agent,"commands",body));
                    String response=client.exchange(terminalRequest);
                    // Status and output only read, so a busy UI thread (TIMEOUT, BUSY) is waited out rather than reported.
                    for(long until=System.nanoTime()+15_000_000_000L;!mutationSent&&transientFailure(response)&&System.nanoTime()<until;response=client.exchange(terminalRequest))
                        try{Thread.sleep(150);}catch(InterruptedException stopped){Thread.currentThread().interrupt();break;}
                    return emit(response,out);
                }
                if(Set.of("watch","watch-state","watch-stop","follow","pause").contains(command)){
                    if(path!=null)throw new IllegalArgumentException();String name=options.remove("--agent");if(!options.isEmpty())throw new IllegalArgumentException();
                    String action=switch(command){case "watch"->"start";case "watch-state"->"state";case "watch-stop"->"stop";default->command;};
                    mutationSent=!command.equals("watch-state");
                    return emit(client.exchange(request("editor/watch",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"action",action,"agent",name==null?"Agent":name))),out);
                }
                if(command.equals("intent")){
                    var intent=intent(options);
                    String document=options.remove("--document"),revision=options.remove("--revision");
                    if((document==null)!=(revision==null)||!options.isEmpty())throw new IllegalArgumentException();
                    Long expectedRevision=revision==null?null:Long.parseLong(revision);
                    if(expectedRevision!=null&&expectedRevision<0)throw new IllegalArgumentException();
                    Map<String,Object> opened=null;
                    if(path!=null){
                        mutationSent=true;
                        opened=result(client.exchange(request("editor/file/open",Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"path",path))));
                    }
                    var settled=result(client.exchange(client.navigationContextRequest()));
                    if(opened!=null)for(String field:List.of("paneId","documentId","documentRevision","caretOffset","selectionStart","selectionEnd","dirty"))
                        if(!Objects.equals(opened.get(field),settled.get(field)))throw new WorkspaceApiException(WorkspaceApiException.Code.CONTEXT_CHANGED,"Opened source changed before intent");
                    if(document!=null&&(!document.equals(settled.get("documentId"))||!expectedRevision.equals(settled.get("documentRevision"))))throw new WorkspaceApiException(WorkspaceApiException.Code.STALE_REVISION,"Intent requires the observed source revision");
                    var params=context(settled);params.put("intent",intent.json());mutationSent=true;
                    return emit(client.exchange(request("editor/agent/intent",params)),out);
                }
                if(command.equals("open")||command.equals("read")&&path!=null){
                    if(path==null)throw new IllegalArgumentException();
                    long offset=command.equals("read")?number(options,"--offset",0):0,limit=command.equals("read")?number(options,"--limit",EditorControl.MAX_READ):1;
                    String agent=command.equals("read")?options.remove("--agent"):null;if(agent==null)agent="Agent";
                    if(!options.isEmpty()||offset>Integer.MAX_VALUE||limit<1||limit>EditorControl.MAX_READ||agent.isBlank()||agent.length()>40||agent.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException();
                    var opening=new LinkedHashMap<String,Object>(Map.of("schemaVersion",1,"instanceId",identity.instanceId(),"windowId",identity.windowId(),"projectId",identity.projectId(),"path",path));
                    mutationSent=true;String response=client.exchange(request("editor/file/open",opening));
                    if(command.equals("open"))return emit(response,out);
                    var opened=result(response);var settled=result(client.exchange(client.navigationContextRequest()));
                    for(String field:List.of("paneId","documentId","documentRevision","caretOffset","selectionStart","selectionEnd","dirty"))
                        if(!Objects.equals(opened.get(field),settled.get(field))){throw new WorkspaceApiException(WorkspaceApiException.Code.CONTEXT_CHANGED,"Opened source changed before reading ("+field+")");}
                    var visible=context(settled);visible.put("offset",offset);visible.put("limit",limit);visible.put("agent",agent);
                    return emit(client.exchange(request("editor/source/read-visible",visible)),out);
                }
                Map<String,Object> context=result(client.exchange(client.navigationContextRequest()));
                var params=context(context); String method;
                switch(command) {
                    case "ui-actions", "ui-state" -> {
                        if(path!=null)throw new IllegalArgumentException();method="editor/ui/"+command.substring(3);
                    }
                    case "ui-action", "ui-text" -> {
                        if(command.equals("ui-action") && path==null || command.equals("ui-text") && path!=null)throw new IllegalArgumentException();
                        String action=command.equals("ui-text")?"find.query":path;
                        long revision=number(options,"--ui-revision",-1);String agent=options.remove("--agent");if(agent==null)agent="Agent";
                        String text="";
                        if(command.equals("ui-text")) {
                            String file=required(options,"--text-file");byte[] bytes=file.equals("-")?input.readNBytes(AgentUiActions.MAX_TEXT*4+1):boundedFile(Path.of(file),AgentUiActions.MAX_TEXT*4);
                            text=WorkspaceFrames.decode(bytes);
                        }
                        new AgentUiActions.Command(action,revision,agent,text);
                        params.put("action",action);params.put("expectedUiRevision",revision);params.put("agent",agent);params.put("text",text);method="editor/ui/invoke";
                    }
                    case "open" -> { if(path==null)throw new IllegalArgumentException();params.put("path",path);method="editor/file/open"; }
                    case "read" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        params.put("offset",number(options,"--offset",0));params.put("limit",number(options,"--limit",EditorControl.MAX_READ));method="editor/source/read";
                    }
                    case "activity" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        params.put("start",number(options,"--start",0));params.put("end",number(options,"--end",0));method="editor/agent/activity";
                    }
                    case "read-file" -> {
                        if(path==null)throw new IllegalArgumentException();params.put("path",path);
                        params.put("offset",number(options,"--offset",0));params.put("limit",number(options,"--limit",EditorControl.MAX_READ));method="editor/project/read";
                    }
                    case "propose-files" -> {
                        if(path!=null)throw new IllegalArgumentException();String file=required(options,"--changes-file");
                        byte[] bytes=file.equals("-")?input.readNBytes(30001):boundedFile(Path.of(file),30000);
                        if(bytes.length>30000)throw new IllegalArgumentException();
                        params.put("changes",MiniJson.parseStrict(WorkspaceFrames.decode(bytes)));String id=options.remove("--request-id");
                        params.put("requestId",id==null?UUID.randomUUID().toString():id);String session=options.remove("--session-id");if(session!=null)params.put("sessionId",session);
                        method="editor/project/propose";
                    }
                    case "watch", "watch-state", "watch-stop", "follow", "pause" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        String action=switch(command){case "watch"->"start";case "watch-state"->"state";case "watch-stop"->"stop";default->command;};
                        String name=options.remove("--agent");params.put("action",action);params.put("agent",name==null?"Agent":name);method="editor/watch";
                    }
                    case "diagnostics", "feedback", "preview", "preview-state", "preview-capture" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        method=switch(command){case "diagnostics"->"editor/diagnostics";case "feedback"->"editor/feedback";case "preview"->"editor/preview/open";case "preview-state"->"editor/preview/state";default->"editor/preview/capture";};
                    }
                    case "progress" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        params.put("sessionId",required(options,"--session-id"));params.put("agent",required(options,"--agent"));params.put("phase",required(options,"--phase"));
                        params.put("completed",number(options,"--completed",0));params.put("total",number(options,"--total",0));
                        params.put("start",number(options,"--start",0));params.put("end",number(options,"--end",0));method="editor/agent/progress";
                    }
                    case "activity-state" -> { if(path!=null)throw new IllegalArgumentException();method="editor/agent/state"; }
                    case "cancel" -> { if(path!=null)throw new IllegalArgumentException();params.put("sessionId",required(options,"--session-id"));method="editor/agent/cancel"; }
                    case "propose", "replace" -> {
                        if(path!=null)throw new IllegalArgumentException();
                        String document=options.remove("--document");long revision=number(options,"--revision",-1);
                        if(document==null || !document.equals(context.get("documentId")) || !Long.valueOf(revision).equals(context.get("documentRevision")))
                            throw new WorkspaceApiException(WorkspaceApiException.Code.STALE_REVISION,"Read the intended document before proposing edits");
                        String textFile=options.remove("--text-file");if(textFile==null)throw new IllegalArgumentException();
                        byte[] bytes=textFile.equals("-")?input.readNBytes(EditorControl.MAX_REPLACEMENT*4+1):boundedFile(Path.of(textFile),EditorControl.MAX_REPLACEMENT*4);
                        String replacement=WorkspaceFrames.decode(bytes);
                        if(replacement.length()>EditorControl.MAX_REPLACEMENT)throw new IllegalArgumentException();
                        params.put("start",command.equals("replace")?0L:number(options,"--start",-1));
                        params.put("end",command.equals("replace")?context.get("documentLength"):number(options,"--end",-1));
                        params.put("text",replacement);String id=options.remove("--request-id");params.put("requestId",id==null?UUID.randomUUID().toString():id);
                        String session=options.remove("--session-id");if(session!=null)params.put("sessionId",session);
                        method="editor/edits/propose";
                    }
                    default -> throw new IllegalArgumentException();
                }
                String captureOutput=command.equals("preview-capture")?required(options,"--output"):null;
                if(!options.isEmpty())throw new IllegalArgumentException();
                mutationSent=EditorControl.mutation(method);
                String response=client.exchange(request(method,params));
                if(captureOutput!=null){
                    var observation=MiniJson.asObject(result(response).get("observation"));byte[] png=Base64.getDecoder().decode((String)observation.get("data"));
                    if(png.length>20000)throw new IllegalArgumentException();Files.write(Path.of(captureOutput),png,StandardOpenOption.CREATE_NEW);
                    var clean=new LinkedHashMap<>(observation);clean.remove("data");out.println(MiniJson.stringify(clean));return 0;
                }
                return emit(response,out);
            }
        } catch(WorkspaceApiException failure) {
            boolean unknown=mutationSent && Set.of(WorkspaceApiException.Code.TIMEOUT,WorkspaceApiException.Code.SESSION_INVALID,WorkspaceApiException.Code.SESSION_EXPIRED,WorkspaceApiException.Code.OUTCOME_UNKNOWN).contains(failure.code());
            var data=new LinkedHashMap<String,Object>(Map.of("code",unknown?"OUTCOME_UNKNOWN":failure.code().name(),"outcome",unknown?"unknown":"rejected"));
            if(failure.code()==WorkspaceApiException.Code.BUSY)data.put("hint","Another Shed action is still running, perhaps waiting for the person to answer in Shed; try again once it finishes");
            if(unknown)data.put("hint","Shed did not confirm the outcome; check the Shed window or read the state again before repeating the command");
            // Keep what Shed actually answered, so an unknown outcome can be traced.
            if(unknown&&failure.code()!=WorkspaceApiException.Code.OUTCOME_UNKNOWN)data.put("cause",failure.code().name()+(failure.getMessage()==null?"":": "+failure.getMessage()));
            out.println(WorkspaceRpc.error("ctl",-32000,"Control request failed",data));return unknown?79:65;
        } catch(IllegalArgumentException invalid) {
            out.println(WorkspaceRpc.error("ctl",-32602,"Usage: shed ctl help (start here) | shed ctl --connect <descriptor> attach|set <key> <value>|state|sync|open <path>|read|read-file|intent|activity|activity-state|progress|cancel|propose|propose-files|replace|diagnostics|feedback|preview|preview-state|preview-capture|watch|watch-state|watch-stop|follow|pause|session-request|session-status|session-finish|terminal-run|terminal-status|terminal-output|terminal-cancel|ui-actions|ui-state|ui-action|ui-text|ui-targets|ui-inspect|ui-do|ui-run|ui-click|ui-double-click|ui-context|ui-hover|ui-type|ui-key|ui-scroll|ui-select|ui-drag|ui-read|ui-copy|ui-paste|ui-wait|ui-sequence [options]",Map.of("code","INVALID_REQUEST")));return 64;
        } catch(IOException failure) {
            out.println(WorkspaceRpc.error("ctl",-32000,"Control connection or input unavailable",Map.of("code",mutationSent?"OUTCOME_UNKNOWN":"TRANSPORT_ERROR","outcome",mutationSent?"unknown":"rejected")));return mutationSent?79:74;
        }
    }
    static final String HELP="""
        Shed is an editor that coding agents can drive visibly: the human watches files open, reads highlight and edits replay.
        From one of Shed's own terminals: run `shed ctl help` there for step-by-step instructions (`shed ctl attach` asks the human for control).
        From any other terminal: `shed delegate <project> --agent <name> --task-file -` opens the project in Shed, asks the human to approve, and prints the full instructions and environment once approved.
        Every command: shed ctl [--connect <descriptor>] <command> ...; SHED_CONTROL and SHED_DELEGATION select the window and session.
        """;
    /** Asks this terminal's window for control, waits for the human, then remembers the session for later commands in this terminal. */
    private static int attach(Path descriptor,Path windowPointer,String path,Map<String,String> options,InputStream input,PrintWriter out)throws IOException {
        if(windowPointer==null)throw new IllegalArgumentException(); // outside Shed's terminals, use `shed delegate`
        String agent=required(options,"--agent"),file=required(options,"--task-file");
        if(path!=null||!options.isEmpty())throw new IllegalArgumentException();
        String task=WorkspaceFrames.decode(file.equals("-")?input.readNBytes(4097):boundedFile(Path.of(file),4096));
        if(task.isBlank()||task.length()>4096||agent.isBlank()||agent.length()>40||agent.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException();
        new AgentDelegation().request("validate",agent,task);
        String id;
        try{id=ShedDelegateCli.awaitApproval(descriptor,agent,task);}
        catch(WorkspaceApiException declined){out.println(WorkspaceRpc.error("ctl",-32000,"The human did not approve control, or approval timed out",Map.of("code",declined.code().name(),"outcome","rejected")));return 65;}
        catch(InterruptedException stopped){Thread.currentThread().interrupt();out.println(WorkspaceRpc.error("ctl",-32000,"Stopped while waiting for approval",Map.of("code","CANCELLED","outcome","unknown")));return 79;}
        Path session=TerminalAgentAccess.delegationFile(windowPointer);Files.deleteIfExists(session);
        PrivateWorkspaceFiles.create(session.getParent(),session.getFileName().toString(),id.getBytes(StandardCharsets.UTF_8));
        out.println(MiniJson.stringify(Map.of("schemaVersion",1,"state","active","agent",agent,"instructions",AgentTaskInstructions.terminalPrompt(task,agent))));
        return out.checkError()?74:0;
    }
    private static String windowSession(Path pointer){
        try{Path file=TerminalAgentAccess.delegationFile(pointer);return Files.exists(file,LinkOption.NOFOLLOW_LINKS)?new String(PrivateWorkspaceFiles.read(file,128),StandardCharsets.UTF_8).trim():null;}
        catch(IOException|RuntimeException unreadable){return null;}
    }
    static byte[] boundedFile(Path path,int maximum) throws IOException {
        try(var stream=Files.newInputStream(path)){byte[] bytes=stream.readNBytes(maximum+1);if(bytes.length>maximum)throw new IllegalArgumentException();return bytes;}
    }
    private static AgentBufferIntent intent(Map<String,String> options){
        String kind=required(options,"--kind"),status=options.remove("--status"),agent=options.remove("--agent"),raw=options.remove("--ranges");
        var ranges=new ArrayList<AgentEditPresentation.Range>();
        if(raw==null){long start=number(options,"--start",-1),end=number(options,"--end",-1);if(start>Integer.MAX_VALUE||end>Integer.MAX_VALUE)throw new IllegalArgumentException();ranges.add(new AgentEditPresentation.Range((int)start,(int)end));}
        else{
            if(raw.length()>1024||options.containsKey("--start")||options.containsKey("--end"))throw new IllegalArgumentException();
            var pairs=raw.split(",",-1);if(pairs.length>32)throw new IllegalArgumentException();
            for(String pair:pairs){var ends=pair.split(":",-1);if(ends.length!=2)throw new IllegalArgumentException();ranges.add(new AgentEditPresentation.Range(Integer.parseInt(ends[0]),Integer.parseInt(ends[1])));}
        }
        long focus=number(options,"--focus",0);if(focus>Integer.MAX_VALUE)throw new IllegalArgumentException();
        return new AgentBufferIntent(kind,status==null?(kind.equals("verify")?"checking":"active"):status,agent==null?"Agent":agent,ranges,(int)focus);
    }
    static String request(String method,Map<String,Object> params){return MiniJson.stringify(Map.of("jsonrpc","2.0","id","ctl","method",method,"params",params));}
    static Map<String,Object> context(Map<String,Object> value){
        var p=new LinkedHashMap<String,Object>();
        for(String key:List.of("schemaVersion","instanceId","windowId","projectId","paneId","documentId","documentRevision","contextRevision","caretOffset","selectionStart","selectionEnd"))p.put(key,value.get(key));
        return p;
    }
    static Map<String,Object> result(String response){
        var envelope=MiniJson.asObject(MiniJson.parseStrict(response));
        if(envelope.containsKey("error")){
            var error=MiniJson.asObject(envelope.get("error"));var data=MiniJson.asObject(error.get("data"));
            throw new WorkspaceApiException(WorkspaceApiException.Code.valueOf((String)data.get("code")),"Control request rejected");
        }
        return MiniJson.asObject(envelope.get("result"));
    }
    private static String required(Map<String,String> options,String key){String value=options.remove(key);if(value==null)throw new IllegalArgumentException();return value;}
    private static long number(Map<String,String> options,String key,long fallback){String raw=options.remove(key);long n=raw==null?fallback:Long.parseLong(raw);if(n<0)throw new IllegalArgumentException();return n;}
    private static boolean transientFailure(String response){
        try{var error=MiniJson.asObject(MiniJson.asObject(MiniJson.parseStrict(response)).get("error"));var data=error==null?null:MiniJson.asObject(error.get("data"));
            return data!=null&&Set.of("TIMEOUT","BUSY").contains(String.valueOf(data.get("code")));}catch(RuntimeException unreadable){return false;}
    }
    private static int emit(String response,PrintWriter output){output.println(response);return output.checkError()?74:MiniJson.asObject(MiniJson.parseStrict(response)).containsKey("error")?65:0;}
}
