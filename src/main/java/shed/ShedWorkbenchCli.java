package shed;

import java.io.*;
import java.nio.file.Path;
import java.util.*;

/** Harness-neutral frontend for semantic controls; neither a shell driver nor a desktop robot. */
final class ShedWorkbenchCli {
    static final Set<String> COMMANDS=Set.of("set","git","tests","allowed","workspace","quit","language","search","files","definition","references","ui-targets","ui-inspect","ui-do","ui-scroll","ui-click","ui-double-click","ui-context","ui-hover","ui-type","ui-key","ui-select","ui-drag","ui-copy","ui-paste","ui-read","ui-run","ui-wait","ui-sequence");
    static boolean readonly(String command){return Set.of("ui-targets","ui-inspect","ui-wait").contains(command);}
    /** Opens a fresh control connection for the same session. */
    interface Reconnect{WorkspaceBridgeClient open()throws IOException;}
    /** Requests sent on one connection before reconnecting, below the client's per-connection limit. */
    static final int REQUESTS_PER_CONNECTION=WorkspaceStatusProtocol.MAX_QUERIES-8;
    private WorkspaceBridgeClient client;
    private final Reconnect reconnect;
    private WorkspaceBridgeClient reopened;
    private int sent;
    private final WorkspaceStatusAttachment.Descriptor identity;
    private final InputStream input;
    private ShedWorkbenchCli(WorkspaceBridgeClient client,Reconnect reconnect,WorkspaceStatusAttachment.Descriptor identity,InputStream input){this.client=client;this.reconnect=reconnect;this.identity=identity;this.input=input;}
    static int run(WorkspaceBridgeClient client,WorkspaceStatusAttachment.Descriptor identity,String command,String target,Map<String,String> options,InputStream input,PrintWriter out)throws IOException{
        return run(client,null,identity,command,target,options,input,out);
    }
    static int run(WorkspaceBridgeClient client,Reconnect reconnect,WorkspaceStatusAttachment.Descriptor identity,String command,String target,Map<String,String> options,InputStream input,PrintWriter out)throws IOException{
        var cli=new ShedWorkbenchCli(client,reconnect,identity,input);
        try{return cli.run(command,target,options,out);}
        finally{if(cli.reopened!=null)cli.reopened.close();}
    }
    private int run(String command,String target,Map<String,String> options,PrintWriter out)throws IOException{
        var cli=this;Map<String,Object> result;
        if(command.equals("ui-targets")){if(target!=null)throw new IllegalArgumentException();int offset=number(options,"--offset",0);if(!options.isEmpty())throw new IllegalArgumentException();result=cli.exchange("state",Map.of("offset",offset));}
        else if(command.equals("ui-inspect")){if(target==null)throw new IllegalArgumentException();int offset=number(options,"--offset",0);if(!options.isEmpty())throw new IllegalArgumentException();result=cli.exchange("inspect",Map.of("target",target,"offset",offset));}
        else if(command.equals("ui-wait")){if(target!=null)throw new IllegalArgumentException();int timeout=number(options,"--timeout-ms",2500);String id=options.remove("--request-id");if(timeout<50||timeout>3000||!options.isEmpty())throw new IllegalArgumentException();long until=System.nanoTime()+timeout*1_000_000L;int polls=0;do{result=cli.exchange("state",Map.of("offset",0));var state=MiniJson.asObject(result.get("observation"));var last=MiniJson.asObject(state.get("last"));if((id==null||id.equals(String.valueOf(last.get("id"))))&&Set.of("painted","ui-updated","failed","idle").contains(last.get("stage"))&&!Boolean.TRUE.equals(state.get("busy"))){if("failed".equals(last.get("stage")))throw new WorkspaceApiException(WorkspaceApiException.Code.valueOf((String)last.get("code")),"UI action failed");break;}if(System.nanoTime()>until||++polls>60)throw new WorkspaceApiException(WorkspaceApiException.Code.TIMEOUT,"UI is still pending; inspect the active dialog or tool");try{Thread.sleep(50);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new WorkspaceApiException(WorkspaceApiException.Code.CANCELLED,"UI wait cancelled");}}while(true);}
        else if(command.equals("set")){
            // shed ctl set <key> <value>: one setting, changed visibly in the Settings window, then the outcome.
            String value=options.remove("--value"),agent=options.remove("--agent");if(agent==null)agent="Agent";
            if(target==null||value==null||!options.isEmpty())throw new IllegalArgumentException();
            var outcome=cli.runAndWait("action/settings.set",agent,MiniJson.stringify(Map.of("key",target,"value",value)),180_000,"still waiting; check Settings or a question in Shed");
            result=Map.of("schemaVersion",2,"key",target,"value",value,"finished",outcome.get("finished"),"ok",outcome.get("ok"),"result",outcome.get("result"));
        }
        else if(command.equals("search")||command.equals("files")){
            // shed ctl search <text> [--mode literal|regex|word] [--match-case true|false] [--include glob] [--exclude glob]
            // shed ctl files <name or glob>: done visibly in the Search panel or file finder; prints what was found.
            String agent=options.remove("--agent");if(agent==null)agent="Agent";
            var value=findValue(command,target,options);
            String id=command.equals("search")?"action/search.text":"action/files.find";
            var outcome=cli.runAndWait(id,agent,MiniJson.stringify(value),60_000,"still in progress; check Shed");
            var found=Boolean.TRUE.equals(outcome.get("finished"))?cli.items(id):List.<String>of();
            result=Map.of("schemaVersion",2,"finished",outcome.get("finished"),"ok",outcome.get("ok"),"result",outcome.get("result"),"items",found);
        }
        else if(command.equals("definition")||command.equals("references")){
            // shed ctl definition|references [--line N --column N]: the symbol at the caret, or at that 1-based position in the active file.
            String agent=options.remove("--agent");if(agent==null)agent="Agent";String line=options.remove("--line"),column=options.remove("--column");
            if(target!=null||(line==null)!=(column==null)||!options.isEmpty())throw new IllegalArgumentException();
            var value=line==null?Map.<String,Object>of():Map.<String,Object>of("line",Long.parseLong(line),"column",Long.parseLong(column));
            String id="action/symbol."+command;
            var outcome=cli.runAndWait(id,agent,MiniJson.stringify(value),20_000,"still waiting for the language server");
            var found=Boolean.TRUE.equals(outcome.get("finished"))?cli.items(id):List.<String>of();
            result=Map.of("schemaVersion",2,"finished",outcome.get("finished"),"ok",outcome.get("ok"),"result",outcome.get("result"),"items",found);
        }
        else if(Set.of("allowed","workspace","quit","language").contains(command)){
            // Steps that widen what agents may do wait for the person's answer in Shed.
            String value=options.remove("--value"),agent=options.remove("--agent");if(agent==null)agent="Agent";
            if(value==null||!options.isEmpty())throw new IllegalArgumentException();
            String id="action/admin."+(command.equals("allowed")?"commands":command);
            long wait=command.equals("language")?45L*60_000:11L*60_000;
            // Changing workspace folders and quitting end the agent's session once the person allows them, so the
            // session ending (or, for quit, the connection closing) is the success answer, not an unknown outcome.
            boolean endsSession=command.equals("quit")||command.equals("workspace")&&!value.contains("\"list\"");
            Map<String,Object> outcome;
            try{outcome=cli.runAndWait(id,agent,value,wait,"still waiting; check Shed");}
            catch(WorkspaceApiException ended){
                if(!endsSession||!Set.of(WorkspaceApiException.Code.AUTHORIZATION_REVOKED,WorkspaceApiException.Code.SESSION_INVALID,WorkspaceApiException.Code.SESSION_EXPIRED).contains(ended.code()))throw ended;
                outcome=Map.of("finished",true,"ok",true,"result",command.equals("quit")?"Shed is quitting; this session has ended":"The person allowed it; Shed changed its workspace and this session has ended");
            }
            catch(IOException closed){
                if(!command.equals("quit"))throw closed;
                outcome=Map.of("finished",true,"ok",true,"result","Shed is quitting; this session has ended");
            }
            boolean finished=Boolean.TRUE.equals(outcome.get("finished"));
            var found=finished&&value.contains("\"list\"")&&!endsSession?cli.items(id):List.<String>of();
            result=Map.of("schemaVersion",2,"finished",finished,"ok",outcome.get("ok"),"result",outcome.get("result"),"items",found);
        }
        else if(command.equals("tests")){
            // shed ctl tests [list] | run [ids...] | failed: done in the Tests panel; prints each test's outcome.
            String value=options.remove("--value"),agent=options.remove("--agent");if(agent==null)agent="Agent";
            if(value==null||!options.isEmpty())throw new IllegalArgumentException();
            String id="action/tests.run";
            var outcome=cli.runAndWait(id,agent,value,AgentTestActions.RUN_TIMEOUT_NS/1_000_000L+5_000,"still running; check the Tests panel");
            boolean finished=Boolean.TRUE.equals(outcome.get("finished"));String summary=String.valueOf(outcome.get("result"));
            var found=finished?cli.items(id):List.<String>of();
            // ok means the run finished and nothing failed ("0 failed" is fine).
            boolean ok=finished&&!summary.startsWith("Error")&&!summary.matches("(?s).*\\b[1-9][0-9]* failed.*");
            result=Map.of("schemaVersion",2,"finished",finished,"ok",ok,"result",summary,"items",found);
        }
        else if(command.equals("git")){
            // shed ctl git <stage|unstage|commit|branch|switch|fetch|pull|push|conflicts|resolve|continue|log|diff|show> ...: done visibly in Source Control, then the outcome.
            String value=options.remove("--value"),agent=options.remove("--agent");if(agent==null)agent="Agent";
            if(target==null||value==null||!options.isEmpty())throw new IllegalArgumentException();
            String id="action/git."+target;
            var outcome=cli.runAndWait(id,agent,value,Set.of("fetch","pull","push","continue").contains(target)?300_000:30_000,"still in progress; check Source Control");
            var found=Set.of("conflicts","log","diff","show").contains(target)&&Boolean.TRUE.equals(outcome.get("finished"))?cli.items(id):List.<String>of();
            result=Map.of("schemaVersion",2,"operation",target,"finished",outcome.get("finished"),"ok",outcome.get("ok"),"result",outcome.get("result"),"items",found);
        }
        else if(command.equals("ui-sequence")){
            if(target!=null)throw new IllegalArgumentException();String file=required(options,"--steps-file"),agent=options.remove("--agent");if(agent==null)agent="Agent";if(!options.isEmpty())throw new IllegalArgumentException();
            var steps=MiniJson.asArray(MiniJson.parseStrict(cli.file(file,24_000)));if(steps==null||steps.isEmpty()||steps.size()>32)throw new IllegalArgumentException();
            var results=new ArrayList<Object>();for(Object raw:steps){var step=MiniJson.asObject(raw);if(step==null||!step.keySet().equals(Set.of("kind","target","args")))throw new IllegalArgumentException();results.add(cli.perform((String)step.get("kind"),(String)step.get("target"),agent,null,MiniJson.asObject(step.get("args"))));}
            result=Map.of("schemaVersion",2,"results",results);
        }else{
            if(target==null)throw new IllegalArgumentException();String agent=options.remove("--agent");if(agent==null)agent="Agent";String expected=options.remove("--ui-revision");
            String kind;Map<String,Object> args;
            switch(command){
                case "ui-do"->{kind=required(options,"--kind");args=MiniJson.asObject(MiniJson.parseStrict(cli.file(required(options,"--args-file"),24_000)));}
                case "ui-scroll"->{kind="scroll";String axis=options.remove("--axis"),unit=options.remove("--unit");String amount=required(options,"--amount");args=Map.of("axis",axis==null?"vertical":axis,"unit",unit==null?"lines":unit,"amount",Long.parseLong(amount));}
                case "ui-type"->{kind="text";String mode=options.remove("--mode");args=Map.of("mode",mode==null?"set":mode,"text",cli.file(required(options,"--text-file"),AgentUiRequest.MAX_TEXT*4),"start",(long)number(options,"--start",0),"end",(long)number(options,"--end",0));}
                case "ui-key"->{kind="key";args=Map.of("key",required(options,"--key"));}
                case "ui-read","ui-drag"->{kind=command.substring(3);args=Map.of("start",(long)number(options,"--start",0),"end",(long)number(options,"--end",0));}
                case "ui-select","ui-double-click","ui-context"->{kind=command.substring(3);args=Map.of("index",(long)number(options,"--index",0));}
                case "ui-run"->{kind="action";String file=options.remove("--value-file");args=Map.of("value",file==null?"":cli.file(file,4096*4));if(!target.startsWith("action/"))target="action/"+target;}
                default->{kind=command.substring(3);args=Map.of();}
            }
            if(!options.isEmpty())throw new IllegalArgumentException();result=cli.perform(kind,target,agent,expected,args);
        }
        out.println(MiniJson.stringify(Map.of("jsonrpc","2.0","id","ctl","result",result)));return out.checkError()?74:0;
    }
    /** Arguments for shed ctl git, checked before anything is sent; the action's value. */
    /** shed ctl git log [count]. */
    static Map<String,Object> logValue(List<String> args){
        if(args.size()>1)throw new IllegalArgumentException();
        long limit=args.isEmpty()?20:Long.parseLong(args.getFirst());
        var value=Map.<String,Object>of("limit",limit);
        if(AgentGitActions.problem("log",value)!=null)throw new IllegalArgumentException();
        return value;
    }
    /** shed ctl git diff [<from> [<to>]] [--staged true] [--path <path>]. */
    static Map<String,Object> diffValue(List<String> args,String staged,String path){
        if(args.size()>2||staged!=null&&!staged.equals("true")&&!staged.equals("false"))throw new IllegalArgumentException();
        var value=new LinkedHashMap<String,Object>();
        if(args.size()>0)value.put("from",args.get(0));
        if(args.size()>1)value.put("to",args.get(1));
        if("true".equals(staged))value.put("staged",true);
        if(path!=null)value.put("path",path);
        if(AgentGitActions.problem("diff",value)!=null)throw new IllegalArgumentException();
        return value;
    }
    /**
     * shed ctl allowed [list] | allowed add|remove [--directory D] [--] <words...>; workspace [list] | switch|open|add|remove <folder>;
     * quit; language [list] | detect|install|remove <language> | configure <language> --server <executable> [--server-args <text>].
     */
    static Map<String,Object> adminValue(String command,String op,List<String> words,String directory,String server,String serverArgs){
        var value=new LinkedHashMap<String,Object>();
        String action=command.equals("allowed")?"commands":command;
        if(!command.equals("quit"))value.put("op",op==null?"list":op);
        else if(op!=null||!words.isEmpty())throw new IllegalArgumentException();
        if(directory!=null&&!command.equals("allowed")||(server!=null||serverArgs!=null)&&!"configure".equals(op))throw new IllegalArgumentException();
        switch(command){
            case "allowed"->{if(!words.isEmpty())value.put("argv",List.copyOf(words));if(directory!=null)value.put("directory",directory);}
            case "workspace"->{if(words.size()>1)throw new IllegalArgumentException();if(words.size()==1)value.put("folder",words.getFirst());}
            case "language"->{if(words.size()>1)throw new IllegalArgumentException();if(words.size()==1)value.put("language",words.getFirst());if(server!=null)value.put("command",server);if(serverArgs!=null)value.put("args",serverArgs);}
            default->{}
        }
        if(AgentAdminActions.problem(action,value)!=null)throw new IllegalArgumentException();
        return value;
    }
    /** shed ctl tests [list] | tests run [test ids...] | tests failed. */
    static Map<String,Object> testsValue(String mode,List<String> ids){
        var value=new LinkedHashMap<String,Object>();value.put("mode",mode==null?"list":mode);
        if(!ids.isEmpty())value.put("ids",List.copyOf(ids));
        if(AgentTestActions.problem(value)!=null)throw new IllegalArgumentException();
        return value;
    }
    static Map<String,Object> resolveValue(List<String> args,String side){
        if(args.size()!=1||side==null)throw new IllegalArgumentException();
        var value=Map.<String,Object>of("path",args.getFirst(),"side",side);
        if(AgentGitActions.problem("resolve",value)!=null)throw new IllegalArgumentException();
        return value;
    }
    static Map<String,Object> gitValue(String operation,List<String> args){
        switch(operation){
            case "stage","unstage"->{if(args.isEmpty()||args.size()>64)throw new IllegalArgumentException();return Map.of("paths",List.copyOf(args));}
            case "commit"->{if(args.isEmpty()||args.size()>65||args.getFirst().isBlank())throw new IllegalArgumentException();return Map.of("message",args.getFirst(),"paths",List.copyOf(args.subList(1,args.size())));}
            case "branch","switch"->{if(args.size()!=1)throw new IllegalArgumentException();return Map.of("name",args.getFirst());}
            case "fetch","pull","push","conflicts","continue"->{if(!args.isEmpty())throw new IllegalArgumentException();return Map.of();}
            case "show"->{if(args.size()!=1)throw new IllegalArgumentException();return Map.of("revision",args.getFirst());}
            default->throw new IllegalArgumentException();
        }
    }
    /**
     * Runs an action whose label ends with "#n result" once it finishes (settings.set, git.*), and waits for that
     * label to change so the command can print the outcome.
     */
    private Map<String,Object> runAndWait(String target,String agent,String value,long timeoutMs,String pending)throws IOException{
        // An earlier run of the same action may still be finishing (BUSY): wait for it, then read the label again,
        // so its late result is never reported as this command's.
        String before;long busyUntil=System.nanoTime()+Math.min(timeoutMs,120_000L)*1_000_000L;
        while(true){
            before=label(target);String requestId;
            try{var observation=MiniJson.asObject(perform("action",target,agent,null,Map.of("value",value)).get("observation"));requestId=observation==null?null:String.valueOf(observation.get("id"));}
            catch(WorkspaceApiException failure){
                // CONTEXT_CHANGED here means the window changed between reading its revision and sending the request,
                // so nothing ran; read the revision again and resend, as with BUSY.
                if(!Set.of(WorkspaceApiException.Code.BUSY,WorkspaceApiException.Code.CONTEXT_CHANGED).contains(failure.code())||System.nanoTime()>busyUntil)throw failure;pause(300);continue;}
            // Shed accepts the request, then may still refuse the action itself (BUSY while another of its kind runs,
            // perhaps waiting for the person). Watch for that rather than waiting on a label that will never change.
            String refused=refusal(requestId);
            if(refused==null)break;
            if(!refused.equals("BUSY")||System.nanoTime()>busyUntil)throw new WorkspaceApiException(WorkspaceApiException.Code.valueOf(refused),"UI action failed");
            pause(500);
        }
        String label=before;long until=System.nanoTime()+timeoutMs*1_000_000L;
        while(label.equals(before)&&System.nanoTime()<until){
            try{Thread.sleep(400);}catch(InterruptedException stopped){Thread.currentThread().interrupt();break;}
            // A busy UI thread only delays the answer; keep waiting for the label within this command's own limit.
            try{label=label(target);}catch(WorkspaceApiException busy){if(!Set.of(WorkspaceApiException.Code.TIMEOUT,WorkspaceApiException.Code.BUSY).contains(busy.code()))throw busy;}
        }
        boolean finished=!label.equals(before);String outcome=finished?label.replaceFirst("^.*? #\\d+ ",""):pending;
        return Map.of("finished",finished,"ok",finished&&!outcome.contains("Error")&&!outcome.toLowerCase(Locale.ROOT).contains("failed"),"result",outcome);
    }
    /** Waits briefly for the request to land; returns its error code if Shed refused it, otherwise null. */
    private String refusal(String requestId)throws IOException{
        if(requestId==null)return null;
        long until=System.nanoTime()+10_000_000_000L;
        while(System.nanoTime()<until){
            var state=MiniJson.asObject(exchange("state",Map.of("offset",0)).get("observation"));
            var last=state==null?null:MiniJson.asObject(state.get("last"));
            boolean busy=state!=null&&Boolean.TRUE.equals(state.get("busy"));
            if(last!=null&&requestId.equals(String.valueOf(last.get("id")))){
                if("failed".equals(last.get("stage")))return String.valueOf(last.get("code"));
                if(!busy&&Set.of("painted","ui-updated","idle").contains(last.get("stage")))return null;
            }else if(!busy)return null;
            pause(100);
        }
        return null;
    }
    /** The search.text or files.find value for shed ctl search/files, taking its options; throws when malformed. */
    static Map<String,Object> findValue(String command,String target,Map<String,String> options){
        if(target==null)throw new IllegalArgumentException();
        var value=new LinkedHashMap<String,Object>();
        if(command.equals("search")){
            value.put("query",target);String mode=options.remove("--mode"),caseOption=options.remove("--match-case"),include=options.remove("--include"),exclude=options.remove("--exclude");
            if(mode!=null)value.put("mode",mode);if(include!=null)value.put("include",include);if(exclude!=null)value.put("exclude",exclude);
            if(caseOption!=null){if(!Set.of("true","false").contains(caseOption))throw new IllegalArgumentException();value.put("matchCase",Boolean.parseBoolean(caseOption));}
            if(AgentFindActions.searchProblem(value)!=null)throw new IllegalArgumentException();
        }else{value.put("pattern",target);if(AgentFindActions.filesProblem(value)!=null)throw new IllegalArgumentException();}
        if(!options.isEmpty())throw new IllegalArgumentException();
        return value;
    }
    /** Everything an action found, read 24 at a time. */
    private List<String> items(String id)throws IOException{
        var found=new ArrayList<String>();
        for(int offset=0;offset<AgentFindActions.MAX_RESULTS;offset+=24){
            var observation=MiniJson.asObject(exchange("inspect",Map.of("target",id,"offset",offset)).get("observation"));
            var target=observation==null?null:MiniJson.asObject(observation.get("target"));
            var rows=target==null?null:MiniJson.asArray(target.get("items"));
            if(rows==null||rows.isEmpty())break;
            for(var row:rows)found.add(String.valueOf(MiniJson.asObject(row).get("label")));
            if(rows.size()<24)break;
        }
        return found;
    }
    private String label(String id)throws IOException{
        var observation=MiniJson.asObject(exchange("inspect",Map.of("target",id,"offset",0)).get("observation"));
        var target=observation==null?null:MiniJson.asObject(observation.get("target"));return target==null?"":String.valueOf(target.get("label"));
    }
    private Map<String,Object> perform(String kind,String target,String agent,String expected,Map<String,Object> args)throws IOException{
        long revision=expected==null?((Number)MiniJson.asObject(exchange("state",Map.of("offset",0)).get("observation")).get("revision")).longValue():Long.parseLong(expected);
        var request=new AgentUiRequest(kind,target,agent,revision,args);
        return exchange("perform",Map.of("request",Map.of("schemaVersion",2,"kind",request.kind(),"target",request.target(),"agent",request.agent(),"expectedUiRevision",request.revision(),"args",request.args())));
    }
    /**
     * Shed answers a request on its UI thread and gives up after a short wait (TIMEOUT), or refuses while an earlier
     * request is still queued (BUSY). Reading state is safe to repeat, so those answers are retried for a while
     * instead of failing a command whose action may still be running.
     */
    private Map<String,Object> exchange(String operation,Map<String,Object> extras)throws IOException{
        if(!Set.of("state","inspect").contains(operation))return exchangeOnce(operation,extras);
        long until=System.nanoTime()+15_000_000_000L;
        while(true){
            try{return exchangeOnce(operation,extras);}
            catch(WorkspaceApiException failure){
                if(!Set.of(WorkspaceApiException.Code.TIMEOUT,WorkspaceApiException.Code.BUSY).contains(failure.code())||System.nanoTime()>until)throw failure;
                pause(150);
            }
        }
    }
    private static void pause(long millis){try{Thread.sleep(millis);}catch(InterruptedException stopped){Thread.currentThread().interrupt();}}
    private Map<String,Object> exchangeOnce(String operation,Map<String,Object> extras)throws IOException{
        var params=new LinkedHashMap<String,Object>();params.put("schemaVersion",1);params.put("instanceId",identity.instanceId());params.put("windowId",identity.windowId());params.put("projectId",identity.projectId());params.putAll(extras);
        // SHED_CTL_TRACE=1 logs each request and Shed's answer to standard error, to trace a failing command.
        if(reconnect!=null&&sent>=REQUESTS_PER_CONNECTION){
            var fresh=reconnect.open();if(reopened!=null)reopened.close();reopened=fresh;client=fresh;sent=0;
        }
        sent++;
        boolean trace="1".equals(System.getenv("SHED_CTL_TRACE"));long started=System.nanoTime();
        try{
            var result=ShedControlCli.result(client.exchange(ShedControlCli.request("editor/ui/workbench-"+operation,params)));
            if(trace){var o=MiniJson.asObject(result.get("observation"));System.err.println("trace "+operation+" ok "+(System.nanoTime()-started)/1_000_000+"ms"+(o==null?"":" last="+o.get("last")+" busy="+o.get("busy")));}
            return result;
        }catch(WorkspaceApiException|IOException failure){
            if(trace)System.err.println("trace "+operation+" failed "+(System.nanoTime()-started)/1_000_000+"ms "+failure);
            throw failure;
        }
    }
    private String file(String value,int maximum)throws IOException{byte[] bytes=value.equals("-")?input.readNBytes(maximum+1):ShedControlCli.boundedFile(Path.of(value),maximum);if(bytes.length>maximum)throw new IllegalArgumentException();return WorkspaceFrames.decode(bytes);}
    private static String required(Map<String,String> options,String key){String value=options.remove(key);if(value==null)throw new IllegalArgumentException();return value;}
    private static int number(Map<String,String> options,String key,int fallback){String value=options.remove(key);long n=value==null?fallback:Long.parseLong(value);if(n<0||n>1_048_576)throw new IllegalArgumentException();return (int)n;}
}
