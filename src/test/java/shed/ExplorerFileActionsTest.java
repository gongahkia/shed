package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Explorer right-click changes: valid names, and the checks applied while an agent has control. */
class ExplorerFileActionsTest {
    @TempDir Path project;

    @Test void namesAreSingleSegments() {
        assertNull(ExplorerFileActions.nameProblem("Main.java"));
        assertNull(ExplorerFileActions.nameProblem(".gitignore"));
        assertNotNull(ExplorerFileActions.nameProblem(""));
        assertNotNull(ExplorerFileActions.nameProblem("a/b.java"));
        assertNotNull(ExplorerFileActions.nameProblem(".."));
        assertNotNull(ExplorerFileActions.nameProblem("bad\nname"));
    }

    @Test void agentChangesNeedFilesPermissionAndStayInTheProject() {
        var files=EnumSet.of(AgentUiPermission.NAVIGATE,AgentUiPermission.FILES);
        assertNull(AgentWorkspaceEdits.deniedPaths(List.of(project.resolve("src/New.java")),project,files::contains));
        assertNotNull(AgentWorkspaceEdits.deniedPaths(List.of(project.resolve("src/New.java")),project,EnumSet.of(AgentUiPermission.EDIT)::contains));
        assertNotNull(AgentWorkspaceEdits.deniedPaths(List.of(project.resolve("../elsewhere.txt")),project,files::contains));
        assertNotNull(AgentWorkspaceEdits.deniedPaths(List.of(project),project,files::contains));
        assertNotNull(AgentWorkspaceEdits.deniedPaths(List.of(project.resolve("config/.env")),project,files::contains));
    }
}
