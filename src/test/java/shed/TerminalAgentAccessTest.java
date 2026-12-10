package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pointer files and help for coding CLIs in Shed's own terminals. No window or listener is started. */
class TerminalAgentAccessTest {
    @TempDir Path temporary;

    @Test void pointerNamesTheWindowsAttachmentAndTheSessionFileSitsBesideIt() throws Exception {
        Path directory=PrivateWorkspaceFiles.directory(temporary.resolve("terminals"));
        Path pointer=PrivateWorkspaceFiles.create(directory,"window-1.json",MiniJson.stringify(Map.of("schemaVersion",1,"descriptor","/x/agent-api/a.json")).getBytes(StandardCharsets.UTF_8));
        assertEquals(Path.of("/x/agent-api/a.json"),TerminalAgentAccess.descriptor(pointer));
        assertEquals(directory.resolve("window-1.delegation"),TerminalAgentAccess.delegationFile(pointer));
        Path empty=PrivateWorkspaceFiles.create(directory,"window-2.json","{\"schemaVersion\":1}".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class,()->TerminalAgentAccess.descriptor(empty));
    }

    @Test void launcherQuotingSurvivesSpacesAndQuotes() {
        assertEquals("'/Applications/My Tools/java'",TerminalAgentAccess.quote("/Applications/My Tools/java"));
        assertEquals("'it'\\''s'",TerminalAgentAccess.quote("it's"));
    }

    @Test void helpNeedsNoWindowAndExplainsHowToAskForControl() {
        var out=new ByteArrayOutputStream();
        assertEquals(0,WorkspaceCli.run(new String[]{"ctl","help"},InputStream.nullInputStream(),out,OutputStream.nullOutputStream()));
        String text=out.toString(StandardCharsets.UTF_8);
        if(System.getenv(TerminalAgentAccess.WINDOW)==null)assertTrue(text.contains("shed delegate"),text);
        String terminal=AgentTaskInstructions.terminalHelp();
        assertTrue(terminal.contains("shed ctl attach --agent"));assertTrue(terminal.contains("shed ctl session-finish"));
        assertTrue(terminal.contains("shed ctl ui-targets")||terminal.contains("run ui-targets"),terminal);
        assertFalse(terminal.contains("SHED_DELEGATION in your environment"));
    }

    @Test void attachIsOnlyForShedsOwnTerminals() {
        if(System.getenv(TerminalAgentAccess.WINDOW)!=null)return;
        var out=new ByteArrayOutputStream();
        int code=WorkspaceCli.run(new String[]{"ctl","--connect",temporary.resolve("missing.json").toString(),"attach","--agent","Codex","--task-file","-"},
            new ByteArrayInputStream("Change the theme".getBytes(StandardCharsets.UTF_8)),out,OutputStream.nullOutputStream());
        assertNotEquals(0,code);
    }

    @Test void approvedTerminalAgentsAreToldToUseShortCommands() {
        String text=AgentTaskInstructions.terminalPrompt("Turn on format on save","Codex");
        assertTrue(text.contains("Turn on format on save"));assertTrue(text.contains("shed ctl read <project-relative-path>"),text);
        assertThrows(IllegalArgumentException.class,()->AgentTaskInstructions.terminalPrompt(" ","Codex"));
    }
}
