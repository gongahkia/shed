package shed;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** Plain step descriptions for the chat transcript. No process is started. */
class ChatActivityTest {
    @Test void shedCommandsReadAsPlainSteps() {
        String prefix="/opt/jdk/bin/java -cp /a/shed.jar shed.Texteditor ctl ";
        assertEquals("Read calc.py",ChatActivity.describe(prefix+"read calc.py --agent \"Codex\" --offset 0 --limit 2048"));
        assertEquals("Read src/calc.py",ChatActivity.describe(prefix+"read --agent Codex /Users/me/project/src/calc.py"));
        assertEquals("Checked Shed shows calc.py",ChatActivity.describe(prefix+"sync calc.py --sha256 abc --timeout-ms 2500"));
        assertEquals("Looked at the workbench",ChatActivity.describe(prefix+"ui-targets --offset 0"));
        assertNull(ChatActivity.describe(prefix+"activity-state"));
    }
    @Test void shellWrappersAndCommonToolsAreSummarised() {
        assertEquals("Read calc.py",ChatActivity.describe("/bin/zsh -lc 'cat calc.py'"));
        assertEquals("Read calc.py",ChatActivity.describe("bash -lc \"sed -n 1,40p calc.py\""));
        assertEquals("Edited calc.py",ChatActivity.describe("sed -i '' s/a/b/ calc.py"));
        assertEquals("Searched the project",ChatActivity.describe("rg -n subtract"));
        assertEquals("Ran git status",ChatActivity.describe("git status --short"));
        assertNull(ChatActivity.describe("shasum -a 256 calc.py"));
        assertTrue(ChatActivity.describe("python3 -m pytest -q tests/test_calc.py and more words to make it long enough").length()<=64);
    }
    @Test void toolNamesAndPathsStayShort() {
        assertEquals("Read app/calc.py",ChatActivity.tool("Read","/Users/me/project/app/calc.py"));
        assertEquals("Searched the project",ChatActivity.tool("Grep","subtract"));
        assertNull(ChatActivity.tool("TodoWrite",""));
        assertEquals("calc.py",ChatActivity.shortPath("./calc.py"));
        assertEquals("b/c.py",ChatActivity.shortPath("C:\\a\\b\\c.py"));
    }
}
