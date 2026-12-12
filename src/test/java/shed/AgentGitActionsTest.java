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

    @Test void historyAndCompareCheckTheirArguments() {
        assertNull(AgentGitActions.problem("log",Map.of("limit",20L)));
        assertNotNull(AgentGitActions.problem("log",Map.of("limit",0L)));
        assertNotNull(AgentGitActions.problem("log",Map.of("limit",500L)));
        assertNull(AgentGitActions.problem("diff",Map.of()));
        assertNull(AgentGitActions.problem("diff",Map.of("from","main","to","HEAD~2","path","src")));
        assertNull(AgentGitActions.problem("diff",Map.of("staged",true)));
        assertNotNull(AgentGitActions.problem("diff",Map.of("to","main")));
        assertNotNull(AgentGitActions.problem("diff",Map.of("from","--output=/tmp/x")));
        assertNotNull(AgentGitActions.problem("diff",Map.of("from","a b")));
        assertNotNull(AgentGitActions.problem("diff",Map.of("path","../x")));
        assertNotNull(AgentGitActions.problem("diff",Map.of("staged",true,"from","a","to","b")));
        assertNull(AgentGitActions.problem("show",Map.of("revision","HEAD~1")));
        assertNotNull(AgentGitActions.problem("show",Map.of("revision","-p")));
        assertEquals(List.of("git","diff","--no-color","--no-ext-diff","--cached","main","--","src/A.java"),
            AgentGitActions.command("diff",Map.of("staged",true,"from","main","path","src/A.java")));
        assertEquals(List.of("git","show","--no-color","--no-ext-diff","--format=fuller","--stat","--patch","HEAD","--"),AgentGitActions.command("show",Map.of("revision","HEAD")));
        assertEquals(Map.of("limit",20L),ShedWorkbenchCli.logValue(List.of()));
        assertEquals(Map.of("from","main","staged",true,"path","src"),ShedWorkbenchCli.diffValue(List.of("main"),"true","src"));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.diffValue(List.of("-p"),null,null));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.logValue(List.of("many")));
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"git","log","many"));
        assertEquals(64,ctl("--connect",missing,"git","show"));
        assertEquals(64,ctl("--connect",missing,"git","log","--path","src"));
        assertNotEquals(64,ctl("--connect",missing,"git","diff","main","--staged","true","--path","src"));
        assertNotEquals(64,ctl("--connect",missing,"git","show","HEAD~1"));
    }

    @Test void diffCommandsRunAgainstARealRepository() throws Exception {
        Path repo=temporary.resolve("repo");java.nio.file.Files.createDirectories(repo);
        git(repo,"init","-q");git(repo,"config","user.email","t@example.invalid");git(repo,"config","user.name","T");
        java.nio.file.Files.writeString(repo.resolve("a.txt"),"one\n");git(repo,"add","a.txt");git(repo,"commit","-q","-m","first");
        java.nio.file.Files.writeString(repo.resolve("a.txt"),"two\n");
        String diff=git(repo,AgentGitActions.command("diff",Map.of()).subList(1,AgentGitActions.command("diff",Map.of()).size()).toArray(String[]::new));
        assertTrue(diff.contains("-one")&&diff.contains("+two"),diff);
        var show=AgentGitActions.command("show",Map.of("revision","HEAD"));
        String shown=git(repo,show.subList(1,show.size()).toArray(String[]::new));
        assertTrue(shown.contains("first")&&shown.contains("+one"),shown);
    }

    private static String git(Path repo,String... args)throws Exception{
        var command=new ArrayList<String>(List.of("git","-C",repo.toString()));command.addAll(List.of(args));
        var process=new ProcessBuilder(command).redirectErrorStream(true).start();
        String out=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0,process.waitFor(),out);return out;
    }
}
