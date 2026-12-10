package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Which settings an agent may change, and the shape of shed ctl set. */
class AgentSettingsTest {
    @TempDir Path temporary;

    @Test void appearanceAndEditorSettingsAreOpenToAgents() {
        for(String key:new String[]{"font.size","theme","ui.density","lsp.format.on.save.enabled","ui.reduce.motion","terminal.shell.integration","git.auto.refresh.enabled"})
            assertTrue(ConfigSettingsApplication.agentMayChange(key),key);
    }

    @Test void settingsThatRunProgramsOrLoosenProtectionsStayWithThePerson() {
        for(String key:new String[]{"agent.terminal.attach","agent.opencode.command","agent.opencode.args","terminal.default.profile","shell.command.enabled",
                "process.timeout.ms","lsp.command.execution.enabled","tree.delete.protect.critical","project.config.require.trusted.file",
                "github.review.consent.granted","updates.metadata.url","updates.metadata.public.key","git.remote.actions.enabled","lsp.java.command",null})
            assertFalse(ConfigSettingsApplication.agentMayChange(key),key);
    }

    @Test void setTakesAKeyAndAValue() {
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"set","font.size"));
        assertEquals(64,ctl("--connect",missing,"set","font.size","15","16"));
        assertNotEquals(64,ctl("--connect",missing,"set","font.size","15"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
