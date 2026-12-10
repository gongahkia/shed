package shed;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** A command needs the same agent permission whether it is reached from a menu, a tool window or an agent action. */
class AgentPermissionConsistencyTest {
    @Test void menuCommandsNeedTheSamePermissionAsTheirAgentActions() {
        assertEquals(AgentUiPermission.TOOLS,ShedMenuBar.agentPermission("New Terminal"));
        assertEquals(AgentUiPermission.TOOLS,ShedMenuBar.agentPermission("Terminal"));
        assertEquals(AgentUiPermission.TOOLS,ShedMenuBar.agentPermission("Tasks"));
        assertEquals(AgentUiPermission.TOOLS,ShedMenuBar.agentPermission("Command Palette…"));
        assertEquals(AgentUiPermission.APPEARANCE,ShedMenuBar.agentPermission("Settings…"));
        assertEquals(AgentUiPermission.APPEARANCE,ShedMenuBar.agentPermission("Toggle Minimap"));
        assertEquals(AgentUiPermission.APPEARANCE,ShedMenuBar.agentPermission("Toggle Open Editors"));
        assertEquals(AgentUiPermission.FILES,ShedMenuBar.agentPermission("Save As…"));
        assertEquals(AgentUiPermission.EDIT,ShedMenuBar.agentPermission("Close Buffer"));
        assertEquals(AgentUiPermission.VCS,ShedMenuBar.agentPermission("Source Control…"));
        assertEquals(AgentUiPermission.NAVIGATE,ShedMenuBar.agentPermission("Find…"));
    }

    @Test void toolWindowsUseOneMapping() {
        for(var tab:ToolWindowHost.Tab.values()){
            var expected=switch(tab){case DEBUG,TASKS,TESTS->AgentUiPermission.TOOLS;case GIT->AgentUiPermission.VCS;case REPLACE->AgentUiPermission.EDIT;default->AgentUiPermission.NAVIGATE;};
            assertEquals(expected,ToolWindowHost.agentPermission(tab),tab::name);
        }
        assertEquals(ToolWindowHost.agentPermission(ToolWindowHost.Tab.REPLACE),ShedMenuBar.agentPermission("Replace in Files…"));
        assertEquals(ToolWindowHost.agentPermission(ToolWindowHost.Tab.GIT),ShedMenuBar.agentPermission("Source Control…"));
        assertEquals(ToolWindowHost.agentPermission(ToolWindowHost.Tab.TESTS),ShedMenuBar.agentPermission("Tests"));
    }
}
