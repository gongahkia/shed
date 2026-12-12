package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Go to definition and find references for agents: where they look, and shed ctl's arguments. */
class AgentSymbolActionsTest {
    @TempDir Path temporary;

    @Test void positionsAreTheCaretOrOneBasedLineAndColumn() {
        assertNull(AgentSymbolActions.problem(Map.of()));
        assertNull(AgentSymbolActions.problem(Map.of("line",12L,"column",5L)));
        assertNotNull(AgentSymbolActions.problem(Map.of("line",0L,"column",5L)));
        assertNotNull(AgentSymbolActions.problem(Map.of("line",3L)));
        assertNotNull(AgentSymbolActions.problem(Map.of("offset",40L)));
        assertNotNull(AgentSymbolActions.problem(null));
    }

    @Test void ctlTakesLineAndColumnTogether() {
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"definition","--line","3"));
        assertEquals(64,ctl("--connect",missing,"references","Main.java"));
        assertNotEquals(64,ctl("--connect",missing,"definition"));
        assertNotEquals(64,ctl("--connect",missing,"references","--line","3","--column","9"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
