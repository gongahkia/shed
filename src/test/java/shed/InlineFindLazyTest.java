package shed;

import static org.junit.jupiter.api.Assertions.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** An unused Find shell needs no editor, controls, scanning worker or display. */
class InlineFindLazyTest {
    @Test void idleLifecycleDoesNotConstructControls()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var bar=new InlineFindBar(null);assertEquals(0,bar.getComponentCount());assertFalse(bar.isVisible());
            assertFalse(bar.hasSearchQuery());assertEquals("",bar.queryText());bar.refreshAppearance();bar.onBufferChanged();bar.onDocumentChanged();
            var state=bar.agentState();assertEquals("idle",state.get("phase"));assertEquals("",state.get("query"));assertEquals(0,bar.getComponentCount());
        });
    }
}
