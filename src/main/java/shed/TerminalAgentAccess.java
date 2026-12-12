package shed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

/**
 * Lets a coding CLI started in one of this window's terminals ask for control of this window.
 *
 * <p>Each terminal gets {@code SHED_WINDOW}, the path of an owner-only pointer file naming the window's
 * current control attachment, and a {@code shed} command on {@code PATH} that runs this build. Nothing is
 * granted by that: {@code shed ctl attach} still asks the human in an approval prompt. Setting
 * {@code agent.terminal.attach=false} turns it off.
 */
final class TerminalAgentAccess {
    static final String WINDOW="SHED_WINDOW";
    private final Texteditor editor;
    private final String id=UUID.randomUUID().toString();
    private byte[] written;

    TerminalAgentAccess(Texteditor editor){this.editor=editor;}

    /** Environment for a new terminal; empty when turned off or no project is open. Starts the window's listener if needed. */
    Map<String,String> environment(){
        if(!editor.configManager.getAgentTerminalAttach()||editor.workspaceController.activeRoot()==null)return Map.of();
        try{
            var env=new LinkedHashMap<String,String>();env.put(WINDOW,pointer().toString());
            var bin=shim();if(bin!=null)env.put("PATH",bin+java.io.File.pathSeparator+System.getenv().getOrDefault("PATH",""));
            if(bin!=null&&editor.configManager.getAgentTerminalShedOnly()){shedOnly(bin);env.put("SHED_ONLY","1");}else if(bin!=null)removeShedOnly(bin);
            // The listener only answers authenticated requests, and every control session still needs the human's approval.
            editor.agentDelegation().requireApproval();editor.ensureAgentControl();
            attachmentChanged(editor.visualAttachment());
            return env;
        }catch(IOException|RuntimeException unavailable){return Map.of();}
    }

    /** Called when the window's control attachment starts or stops, so the pointer always names the live one. */
    void attachmentChanged(WorkspaceBridgeServer server){
        try{
            Path pointer=pointer();removePointer(pointer);
            if(server==null||server.descriptor()==null)return;
            byte[] content=MiniJson.stringify(Map.of("schemaVersion",1,"descriptor",server.descriptor().toAbsolutePath().toString())).getBytes(StandardCharsets.UTF_8);
            PrivateWorkspaceFiles.create(pointer.getParent(),pointer.getFileName().toString(),content);written=content;
        }catch(IOException|RuntimeException ignored){written=null;}
    }

    void close(){try{removePointer(pointer());Files.deleteIfExists(delegationFile(pointer()));}catch(IOException|RuntimeException ignored){}}

    private void removePointer(Path pointer)throws IOException{if(written!=null){PrivateWorkspaceFiles.deleteIfMatching(pointer,written);written=null;}}
    private Path directory()throws IOException{return PrivateWorkspaceFiles.directory(Path.of(editor.configManager.getSessionDirectory(),"agent-api","terminals"));}
    private Path pointer()throws IOException{return directory().resolve("window-"+id+".json");}

    /** Where `shed ctl attach` records the approved session, next to the pointer. */
    static Path delegationFile(Path pointer){return pointer.resolveSibling(pointer.getFileName().toString().replace(".json",".delegation"));}

    /** Reads the attachment descriptor a terminal's pointer names. */
    static Path descriptor(Path pointer)throws IOException{
        var value=MiniJson.asObject(MiniJson.parseStrict(new String(PrivateWorkspaceFiles.read(pointer,4096),StandardCharsets.UTF_8)));
        if(value==null||!(value.get("descriptor") instanceof String path)||path.isBlank())throw new IOException("This window has no control attachment");
        return Path.of(path);
    }

    /** A `shed` launcher for this exact build, so agents in the terminal can find Shed without setup. Null on Windows. */
    private Path shim()throws IOException{
        if(System.getProperty("os.name","").startsWith("Windows"))return null;
        var cli=AgentTaskInstructions.cli();var prefix=cli.subList(0,cli.size()-1); // drop the trailing "ctl"
        var script=new StringBuilder("#!/bin/sh\nexec");for(var part:prefix)script.append(' ').append(quote(part));script.append(" \"$@\"\n");
        Path bin=PrivateWorkspaceFiles.directory(directory().resolve("bin")),shed=bin.resolve("shed");
        byte[] bytes=script.toString().getBytes(StandardCharsets.UTF_8);
        if(!Files.isRegularFile(shed,LinkOption.NOFOLLOW_LINKS)||!Arrays.equals(Files.readAllBytes(shed),bytes)){
            Path temporary=Files.createTempFile(bin,"shed",".tmp");
            try{Files.write(temporary,bytes);Files.setPosixFilePermissions(temporary,PosixFilePermissions.fromString("rwx------"));Files.move(temporary,shed,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            finally{Files.deleteIfExists(temporary);}
        }
        return bin;
    }
    /**
     * Shed-only mode: claude and codex started in this terminal lose their own file and shell tools.
     * Claude Code gets a --settings file that denies its file tools (deny rules no user or project setting can undo)
     * and a PreToolUse hook that lets Bash run only shed ctl calls (ShedOnlyCheck). Codex starts in its read-only
     * sandbox and asks the person before anything leaves it; that sandbox also blocks shed ctl's local connection, so
     * Codex asks the person to let shed ctl run outside it.
     */
    private void shedOnly(Path bin)throws IOException{
        var hook=bin.resolve("shed").toString();
        var settings=Map.of(
            "permissions",Map.of("deny",List.of("Edit","Write","MultiEdit","NotebookEdit","Read","Grep","Glob","Agent","mcp__*"),"allow",List.of("Bash(shed ctl *)")),
            "hooks",Map.of("PreToolUse",List.of(Map.of("matcher","Bash","hooks",List.of(Map.of("type","command","command",quote(hook)+" ctl shed-only-check"))))));
        Path file=bin.resolveSibling("claude-shed-only.json");
        write(file,(MiniJson.stringify(settings)+"\n").getBytes(StandardCharsets.UTF_8),"rw-------");
        write(bin.resolve("claude"),wrapper(bin,"claude","--settings "+quote(file.toString())).getBytes(StandardCharsets.UTF_8),"rwx------");
        write(bin.resolve("codex"),wrapper(bin,"codex","--sandbox read-only --ask-for-approval on-request").getBytes(StandardCharsets.UTF_8),"rwx------");
    }
    private void removeShedOnly(Path bin)throws IOException{for(String name:List.of("claude","codex"))Files.deleteIfExists(bin.resolve(name));Files.deleteIfExists(bin.resolveSibling("claude-shed-only.json"));}
    /** A launcher that runs the real program further along PATH with Shed-only options in front of the person's own. */
    static String wrapper(Path bin,String program,String options){
        return String.join("\n",
            "#!/bin/sh",
            "# Shed-only mode (agent.terminal.shed.only): start "+program+" without its own file and shell tools.",
            "self="+quote(bin.toString()),
            "old_ifs=$IFS; IFS=:",
            "for dir in $PATH; do",
            "  IFS=$old_ifs",
            "  [ \"$dir\" = \"$self\" ] && continue",
            "  if [ -x \"$dir/"+program+"\" ] && [ ! -d \"$dir/"+program+"\" ]; then exec \"$dir/"+program+"\" "+options+" \"$@\"; fi",
            "done",
            "echo \"shed: "+program+" is not installed\" >&2",
            "exit 127",
            "");
    }
    private static void write(Path file,byte[] bytes,String mode)throws IOException{
        if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&Arrays.equals(Files.readAllBytes(file),bytes))return;
        Path temporary=Files.createTempFile(file.getParent(),file.getFileName().toString(),".tmp");
        try{Files.write(temporary,bytes);Files.setPosixFilePermissions(temporary,PosixFilePermissions.fromString(mode));Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        finally{Files.deleteIfExists(temporary);}
    }
    static String quote(String value){return "'"+value.replace("'","'\\''")+"'";}
}
