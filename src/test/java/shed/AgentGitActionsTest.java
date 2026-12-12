package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One-step git for agents: what each operation accepts, branch names, and shed ctl git / terminal-output arguments. */
class AgentGitActionsTest {
    @TempDir Path temporary;

    @Test void operationsCheckTheirArguments() {
        assertNull(AgentGitActions.problem("stage",Map.of("paths",List.of("src/A.java"))));
        assertNotNull(AgentGitActions.problem("stage",Map.of("paths",List.of())));
        assertNotNull(AgentGitActions.problem("stage",Map.of("paths",List.of("../outside.txt"))));
        assertNotNull(AgentGitActions.problem("unstage",Map.of("paths",List.of("/etc/hosts"))));
        assertNull(AgentGitActions.problem("commit",Map.of("message","Fix typo","paths",List.of())));
        assertNotNull(AgentGitActions.problem("commit",Map.of("message"," ","paths",List.of())));
        assertNull(AgentGitActions.problem("branch",Map.of("name","feature/login")));
        assertNotNull(AgentGitActions.problem("switch",Map.of("name","--force")));
        assertNull(AgentGitActions.problem("fetch",Map.of()));
        assertNotNull(AgentGitActions.problem("pull",Map.of("name","main")));
        assertNotNull(AgentGitActions.problem("push",Map.of()),"Pushing stays with the person");
    }

    @Test void conflictOperationsCheckTheirArguments() {
        assertNull(AgentGitActions.problem("conflicts",Map.of()));
        assertNull(AgentGitActions.problem("continue",Map.of()));
        assertNotNull(AgentGitActions.problem("abort",Map.of()),"Aborting stays with the person");
        for(String side:List.of("ours","theirs","file")) assertNull(AgentGitActions.problem("resolve",Map.of("path","src/A.java","side",side)),side);
        assertNotNull(AgentGitActions.problem("resolve",Map.of("path","src/A.java","side","both")));
        assertNotNull(AgentGitActions.problem("resolve",Map.of("path","../A.java","side","ours")));
        assertNotNull(AgentGitActions.problem("resolve",Map.of("path","src/A.java")));
        assertNotNull(AgentGitActions.problem("continue",Map.of("path","x")));
        assertEquals(Map.of("path","a.txt","side","theirs"),ShedWorkbenchCli.resolveValue(List.of("a.txt"),"theirs"));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.resolveValue(List.of("a.txt"),null));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.resolveValue(List.of("a.txt","b.txt"),"ours"));
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"git","resolve","a.txt"));
        assertEquals(64,ctl("--connect",missing,"git","resolve","a.txt","--side","mine"));
        assertEquals(64,ctl("--connect",missing,"git","fetch","--side","ours"));
        assertEquals(64,ctl("--connect",missing,"git","abort"));
        assertNotEquals(64,ctl("--connect",missing,"git","resolve","a.txt","--side","file"));
        assertNotEquals(64,ctl("--connect",missing,"git","conflicts"));
    }

    @Test void branchNamesAreSafeGitArguments() {
        for(String good:List.of("main","feature/login","fix-123","release_2.0")) assertNull(TreeGitController.branchNameProblem(good),good);
        for(String bad:List.of("","-c","--force","a..b","a b","feature/","/x","x.lock","HEAD",".hidden","a//b","a;rm","x\n")) assertNotNull(TreeGitController.branchNameProblem(bad),bad);
    }

    @Test void ctlGitBuildsTheActionValue() {
        assertEquals(Map.of("message","Fix typo","paths",List.of("a.txt")),ShedWorkbenchCli.gitValue("commit",List.of("Fix typo","a.txt")));
        assertEquals(Map.of("paths",List.of("a.txt","b.txt")),ShedWorkbenchCli.gitValue("stage",List.of("a.txt","b.txt")));
        assertEquals(Map.of("name","dev"),ShedWorkbenchCli.gitValue("switch",List.of("dev")));
        assertEquals(Map.of(),ShedWorkbenchCli.gitValue("fetch",List.of()));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.gitValue("push",List.of()));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.gitValue("commit",List.of()));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.gitValue("branch",List.of("a","b")));
    }

    @Test void ctlRejectsMalformedGitAndAcceptsOutputOptions() {
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"git","commit"));
        assertEquals(64,ctl("--connect",missing,"git","push"));
        assertEquals(64,ctl("--connect",missing,"git"));
        assertNotEquals(64,ctl("--connect",missing,"git","commit","Fix typo","a.txt"));
        assertNotEquals(64,ctl("--connect",missing,"terminal-output","--request-id","abc","--command","1","--tail","200"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
