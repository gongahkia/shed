package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Delegate Task command shapes only. No CLI is started. */
class CodingClisTest {
    @Test void taskCommandsReadTheTaskFromStandardInputAndKeepPermissionDefaults() {
        var codex=CodingClis.CODEX.taskCommand("codex");assertEquals(List.of("codex","exec","--sandbox","workspace-write","-c",CodingClis.CODEX_LOOPBACK,"-"),codex);
        assertEquals(List.of("claude","-p"),CodingClis.CLAUDE.taskCommand("claude"));assertEquals(List.of("opencode","run"),CodingClis.OPENCODE.taskCommand("opencode"));
        for(var cli:CodingClis.values())assertFalse(cli.taskCommand(cli.executable).stream().anyMatch(a->a.contains("dangerously")||a.equals("--auto")));
    }
}
