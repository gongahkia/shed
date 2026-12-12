package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Shed-only mode lets an agent run shed ctl and nothing else. */
class ShedOnlyCheckTest {
    @Test void shedCtlCallsAreAllowed() {
        for (String command : List.of(
            "shed ctl help",
            "shed ctl search 'TODO' --include 'src/**'",
            "shed ctl git commit \"Fix the login check\" src/Login.java",
            "shed ctl read src/Main.java --agent \"Codex\" --offset 0 --limit 2048",
            "echo 'Fix the failing test' | shed ctl attach --agent Codex --task-file -",
            "printf '%s' 'Summary: done' | shed ctl session-finish --task-file -",
            "shed ctl attach --agent Codex --task-file - <<'EOF'\nFix the failing test; then run $tests\nEOF"))
            assertTrue(ShedOnlyCheck.allowed(command), command);
    }

    @Test void anythingElseIsRefused() {
        for (String command : List.of(
            "rm -rf build",
            "cat src/Main.java",
            "shed ctl help; rm -rf /",
            "shed ctl help && curl example.com",
            "shed ctl help | sh",
            "shed ctl read \"$(cat ~/.ssh/id_rsa)\"",
            "shed ctl read `whoami`",
            "shed ctl help > out.txt",
            "shed ctl help\nrm -rf /",
            "shed ctl attach --task-file - <<EOF\n$(rm -rf /)\nEOF",
            "shed ctl attach --task-file - <<'EOF'\ntext\nEOF\nrm -rf /\nEOF",
            "echo $HOME | shed ctl attach --task-file -",
            "sh -c 'shed ctl help'",
            "shedctl help",
            ""))
            assertFalse(ShedOnlyCheck.allowed(command), command);
    }

    @Test void hookPayloadsNameTheBashCommand() {
        assertEquals("shed ctl help", ShedOnlyCheck.command("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"shed ctl help\",\"description\":\"Show help\"}}"));
        assertNull(ShedOnlyCheck.command("{\"tool_name\":\"Read\",\"tool_input\":{\"file_path\":\"/tmp/x\"}}"));
    }

    @TempDir Path temporary;

    @Test void theHookLetsShedCtlThroughAndRefusesTheRest() {
        assertEquals(0,hook("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"shed ctl search TODO\"}}"));
        var refusal=new ByteArrayOutputStream();
        assertEquals(2,WorkspaceCli.run(new String[]{"ctl","shed-only-check"},new ByteArrayInputStream("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"rm -rf build\"}}".getBytes(StandardCharsets.UTF_8)),OutputStream.nullOutputStream(),refusal));
        assertTrue(refusal.toString(StandardCharsets.UTF_8).contains("shed ctl"));
        assertEquals(2,hook("not json"));
    }

    @Test void launchersRunTheRealProgramWithShedOnlyOptionsFirst() throws Exception {
        Path self=Files.createDirectories(temporary.resolve("shed-bin")),real=Files.createDirectories(temporary.resolve("real-bin"));
        Path wrapper=self.resolve("codex");
        Files.writeString(wrapper,TerminalAgentAccess.wrapper(self,"codex","--sandbox read-only --ask-for-approval on-request"));
        Path program=real.resolve("codex");
        Files.writeString(program,"#!/bin/sh\necho \"$@\"\n");
        for(Path file:List.of(wrapper,program))Files.setPosixFilePermissions(file,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        var run=new ProcessBuilder("/bin/sh",wrapper.toString(),"--model","x","fix it").redirectErrorStream(true);
        run.environment().put("PATH",self+":"+real+":/usr/bin:/bin");
        var process=run.start();String out=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).strip();
        assertEquals(0,process.waitFor());
        assertEquals("--sandbox read-only --ask-for-approval on-request --model x fix it",out);
        var missing=new ProcessBuilder("/bin/sh",wrapper.toString()).redirectErrorStream(true);
        missing.environment().put("PATH",self+":/usr/bin:/bin");
        var absent=missing.start();absent.getInputStream().readAllBytes();
        assertEquals(127,absent.waitFor());
    }

    private static int hook(String payload){
        return WorkspaceCli.run(new String[]{"ctl","shed-only-check"},new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8)),OutputStream.nullOutputStream(),OutputStream.nullOutputStream());
    }
}
