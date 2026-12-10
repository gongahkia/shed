package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Rename and code-action edits an agent triggers stay inside the approved project. */
class AgentWorkspaceEditsTest {
    @TempDir Path project;
    private LspClient.WorkspaceEditOperation text(Path file){return LspClient.WorkspaceEditOperation.textEdit(new LspClient.TextEdit(file.toUri().toString(),0,0,0,1,"x"));}

    @Test void projectEditsPassAndOutsideOrProtectedFilesAreRefused() {
        var all=EnumSet.allOf(AgentUiPermission.class);
        assertNull(AgentWorkspaceEdits.denied(List.of(text(project.resolve("src/A.java")),text(project.resolve("B.java"))),project,all::contains));
        assertNotNull(AgentWorkspaceEdits.denied(List.of(text(project.resolve("A.java")),text(project.resolveSibling("other/C.java"))),project,all::contains));
        assertNotNull(AgentWorkspaceEdits.denied(List.of(text(project.resolve("../escape.java"))),project,all::contains));
        assertNotNull(AgentWorkspaceEdits.denied(List.of(text(project.resolve(".env"))),project,all::contains));
    }

    @Test void fileOperationsNeedFilesPermissionAndEveryEditNeedsEdit() {
        var rename=LspClient.WorkspaceEditOperation.rename(project.resolve("A.java").toUri().toString(),project.resolve("B.java").toUri().toString(),false,false);
        assertNotNull(AgentWorkspaceEdits.denied(List.of(rename),project,EnumSet.of(AgentUiPermission.EDIT)::contains));
        assertNull(AgentWorkspaceEdits.denied(List.of(rename),project,EnumSet.of(AgentUiPermission.EDIT,AgentUiPermission.FILES)::contains));
        assertNotNull(AgentWorkspaceEdits.denied(List.of(text(project.resolve("A.java"))),project,EnumSet.of(AgentUiPermission.NAVIGATE)::contains));
    }
}
