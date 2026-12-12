package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One-step test runs for agents: what shed ctl tests accepts. */
class AgentTestActionsTest {
    @TempDir Path temporary;

    @Test void modesAndIdsAreChecked() {
        assertNull(AgentTestActions.problem(Map.of("mode","list")));
        assertNull(AgentTestActions.problem(Map.of("mode","run")));
        assertNull(AgentTestActions.problem(Map.of("mode","run","ids",List.of("shed.FooTest#works"))));
        assertNull(AgentTestActions.problem(Map.of("mode","failed")));
        assertNotNull(AgentTestActions.problem(Map.of("mode","debug")));
        assertNotNull(AgentTestActions.problem(Map.of("mode","failed","ids",List.of("x"))));
        assertNotNull(AgentTestActions.problem(Map.of("mode","run","ids",List.of())));
        assertNotNull(AgentTestActions.problem(Map.of("mode","run","ids",List.of("a\nb"))));
        assertNotNull(AgentTestActions.problem(Map.of("mode","run","extra",true)));
    }

    @Test void ctlTestsBuildsTheValue() {
        assertEquals(Map.of("mode","list"),ShedWorkbenchCli.testsValue(null,List.of()));
        assertEquals(Map.of("mode","run","ids",List.of("a","b")),ShedWorkbenchCli.testsValue("run",List.of("a","b")));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.testsValue("failed",List.of("a")));
        assertThrows(IllegalArgumentException.class,()->ShedWorkbenchCli.testsValue("watch",List.of()));
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"tests","watch"));
        assertNotEquals(64,ctl("--connect",missing,"tests"));
        assertNotEquals(64,ctl("--connect",missing,"tests","run","shed.FooTest"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
