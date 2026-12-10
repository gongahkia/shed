package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Point;
import javax.swing.*;
import org.junit.jupiter.api.Test;

/** Agent actions point at the control they use; the window centre is only the fallback. */
class AgentUiTargetAnchorTest {
    @Test void actionsUseTheirAnchorAndFallBackToTheCentre() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var root=new JRootPane();root.setSize(800,600);
            var anchored=new AgentUiTarget("action/explorer.toggle","Toggle Explorer",root,AgentUiPermission.NAVIGATE,v->{},()->new Point(12,40));
            assertEquals(new Point(12,40),anchored.point(-1));
            var unavailable=new AgentUiTarget("action/panel.git","Open GIT",root,AgentUiPermission.VCS,v->{},()->null);
            assertEquals(new Point(400,300),unavailable.point(-1));
            var plain=new AgentUiTarget("action/focus.toggle","Focus mode",root,AgentUiPermission.NAVIGATE,v->{});
            assertEquals(new Point(400,300),plain.point(-1));
        });
    }
}
