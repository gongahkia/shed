package shed;

import java.awt.Component;
import javax.swing.JComponent;
import javax.swing.ToolTipManager;

/** Optional motion policy shared across native surfaces; state changes themselves remain immediate. */
final class UiMotion {
    private UiMotion(){ }
    static boolean enabled(Component component){
        if(Boolean.getBoolean("prefers.reduced.motion")||Boolean.getBoolean("shed.reducedMotion")||"false".equalsIgnoreCase(System.getProperty("shed.caretAnimation")))return false;
        for(Component current=component;current!=null;current=current.getParent())if(current instanceof JComponent c&&(Boolean.FALSE.equals(c.getClientProperty("shed.caretAnimation"))||Boolean.TRUE.equals(c.getClientProperty("prefers.reduced.motion"))))return false;
        return true;
    }
    static void installTooltips(){var tips=ToolTipManager.sharedInstance();tips.setInitialDelay(450);tips.setReshowDelay(750);tips.setDismissDelay(10000);}
}
