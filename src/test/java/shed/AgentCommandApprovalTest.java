package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Allowed commands, the whole output of finished commands, and feedback that keeps the end of long output. */
class AgentCommandApprovalTest {
    @TempDir Path temporary;

    @Test void allowedCommandsMatchExactlyAndStayOutOfTheProject() throws Exception {
        Path project=Files.createDirectories(temporary.resolve("project")),sub=Files.createDirectories(project.resolve("app"));
        var store=temporary.resolve("settings/agent-command-allowlist.json");
        var list=new AgentCommandAllowList(store);
        var test=new AgentCommandPlan.Command(List.of("make","test"),project,60);
        var plan=new AgentCommandPlan("check",List.of(test));
        assertFalse(list.allows(project,plan));
        list.add(project,List.of(AgentCommandAllowList.entry(project,test)));
        assertTrue(list.allows(project,plan));
        assertTrue(Files.isRegularFile(store));
        assertFalse(Files.exists(project.resolve("agent-command-allowlist.json")));
        assertFalse(list.allows(project,new AgentCommandPlan("x",List.of(new AgentCommandPlan.Command(List.of("make","test","clean"),project,60)))));
        assertFalse(list.allows(project,new AgentCommandPlan("x",List.of(new AgentCommandPlan.Command(List.of("make","test"),sub,60)))));
        assertFalse(list.allows(project,new AgentCommandPlan("x",List.of(test,new AgentCommandPlan.Command(List.of("rm","-rf","build"),project,60)))));
        assertFalse(list.allows(temporary.resolve("other"),plan));
        assertEquals(List.of(new AgentCommandAllowList.Entry(List.of("make","test"),".")),new AgentCommandAllowList(store).entries(project));
        list.remove(project,list.entries(project).getFirst());
        assertFalse(list.allows(project,plan));
    }

    @Test void longOutputKeepsItsEndForTheAgent() {
        String text="START\n"+"x".repeat(50_000)+"\nTests run: 875, Failures: 0\n";
        String shortened=AgentCommandPlan.shorten(text,7000);
        assertTrue(shortened.length()<7200,"length "+shortened.length());
        assertTrue(shortened.startsWith("START"));
        assertTrue(shortened.endsWith("Tests run: 875, Failures: 0\n"));
        assertTrue(shortened.contains("terminal-output"));
        assertEquals("short",AgentCommandPlan.shorten("short",7000));
    }

    @Test void wholeOutputIsReadAPageAtATime() {
        String text="a".repeat(20_000)+"END";
        var first=AgentTerminalRequests.outputPage(List.of(text),"{}");
        assertEquals(20_003L,first.get("total"));
        assertEquals(16_000,((String)first.get("text")).length());
        assertEquals(16_000L,first.get("next"));
        var second=AgentTerminalRequests.outputPage(List.of(text),"{\"offset\":16000}");
        assertTrue(((String)second.get("text")).endsWith("END"));
        assertFalse(second.containsKey("next"));
        assertEquals("aEND",AgentTerminalRequests.outputPage(List.of(text),"{\"tail\":4}").get("text"));
        assertThrows(WorkspaceApiException.class,()->AgentTerminalRequests.outputPage(List.of(text),"{\"command\":2}"));
        assertThrows(WorkspaceApiException.class,()->AgentTerminalRequests.outputPage(List.of(),"{}"));
        assertThrows(WorkspaceApiException.class,()->AgentTerminalRequests.outputPage(List.of(text),"{\"limit\":99999}"));
    }
}
