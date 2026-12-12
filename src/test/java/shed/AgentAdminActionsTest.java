package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Agent actions that widen what agents may do: what they accept, and how shed ctl builds them. */
class AgentAdminActionsTest {
    @TempDir Path temporary;

    @Test void allowedCommandsCheckTheirArguments() {
        assertNull(AgentAdminActions.problem("commands",Map.of("op","list")));
        assertNull(AgentAdminActions.problem("commands",Map.of("op","add","argv",List.of("make","test"))));
        assertNull(AgentAdminActions.problem("commands",Map.of("op","remove","argv",List.of("npm","test","--","--watch"),"directory","web")));
        assertNotNull(AgentAdminActions.problem("commands",Map.of("op","add","argv",List.of())));
        assertNotNull(AgentAdminActions.problem("commands",Map.of("op","add","argv",List.of("make"),"directory","../elsewhere")));
        assertNotNull(AgentAdminActions.problem("commands",Map.of("op","add","argv",List.of("make"),"directory","/etc")));
        assertNotNull(AgentAdminActions.problem("commands",Map.of("op","add","argv",List.of("a\nb"))));
        assertNotNull(AgentAdminActions.problem("commands",Map.of("op","list","argv",List.of("x"))));
    }

    @Test void workspaceQuitAndLanguageCheckTheirArguments() {
        assertNull(AgentAdminActions.problem("workspace",Map.of("op","list")));
        assertNull(AgentAdminActions.problem("workspace",Map.of("op","switch","folder","shed")));
        assertNull(AgentAdminActions.problem("workspace",Map.of("op","open","folder",temporary.toString())));
        assertNotNull(AgentAdminActions.problem("workspace",Map.of("op","open","folder","relative/path")));
        assertNotNull(AgentAdminActions.problem("workspace",Map.of("op","switch")));
        assertNull(AgentAdminActions.problem("quit",Map.of()));
        assertNotNull(AgentAdminActions.problem("quit",Map.of("now",true)));
        assertNull(AgentAdminActions.problem("language",Map.of("op","install","language","java")));
        assertNull(AgentAdminActions.problem("language",Map.of("op","configure","language","py","command","/usr/bin/pylsp","args","--check-parent-process")));
        assertNotNull(AgentAdminActions.problem("language",Map.of("op","configure","language","py")));
        assertNotNull(AgentAdminActions.problem("language",Map.of("op","install","language","java","command","x")));
        assertNotNull(AgentAdminActions.problem("nothing",Map.of()));
    }

    @Test void foldersResolveToWorkspaceRootsOrRealDirectories() throws IOException {
        Path one=Files.createDirectories(temporary.resolve("one")).toRealPath();
        assertEquals(one,AgentAdminActions.resolveFolder(List.of(one),"one","switch"));
        assertEquals(one,AgentAdminActions.resolveFolder(List.of(one),one.toString(),"remove"));
        assertNull(AgentAdminActions.resolveFolder(List.of(one),"two","switch"));
        assertEquals(one,AgentAdminActions.resolveFolder(List.of(),one.toString(),"open"));
        assertNull(AgentAdminActions.resolveFolder(List.of(),temporary.resolve("missing").toString(),"open"));
    }

    @Test void ctlBuildsTheValues() {
        assertEquals(Map.of("op","list"),ShedWorkbenchCli.adminValue("allowed",null,List.of(),null,null,null));
        assertEquals(Map.of("op","add","argv",List.of("make","test"),"directory","web"),ShedWorkbenchCli.adminValue("allowed","add",List.of("make","test"),"web",null,null));
        assertEquals(Map.of(),ShedWorkbenchCli.adminValue("quit",null,List.of(),null,null,null));
        assertEquals(Map.of("op","configure","language","py","command","pylsp"),ShedWorkbenchCli.adminValue("language","configure",List.of("py"),null,"pylsp",null));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.adminValue("quit","now",List.of(),null,null,null));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.adminValue("workspace","switch",List.of("a","b"),null,null,null));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.adminValue("language","install",List.of("java"),null,"x",null));
        String missing=temporary.resolve("missing.json").toString();
        assertNotEquals(64,ctl("--connect",missing,"allowed","add","--","npm","test","--","--watch"));
        assertNotEquals(64,ctl("--connect",missing,"allowed","add","--directory","web","make","test"));
        assertEquals(64,ctl("--connect",missing,"allowed","add"));
        assertNotEquals(64,ctl("--connect",missing,"quit"));
        assertEquals(64,ctl("--connect",missing,"quit","now"));
        assertNotEquals(64,ctl("--connect",missing,"workspace","open",temporary.toString()));
        assertNotEquals(64,ctl("--connect",missing,"language","configure","py","--server","pylsp"));
        assertNotEquals(64,ctl("--connect",missing,"git","push"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
