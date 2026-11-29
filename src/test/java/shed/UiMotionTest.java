package shed;

import static org.junit.jupiter.api.Assertions.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class UiMotionTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temporary;
    @Test void reducedMotionHasASavedGuiSetting()throws Exception{
        String home=System.getProperty("user.home");
        try{System.setProperty("user.home",temporary.toString());var config=new ConfigManager();assertFalse(config.getUiReduceMotion());config.setAndPersist("ui.reduce.motion","true");assertTrue(new ConfigManager().getUiReduceMotion());}
        finally{if(home==null)System.clearProperty("user.home");else System.setProperty("user.home",home);}
    }
    @Test void reducedMotionAndAncestorOverridesKeepAStaticFeedbackPath()throws Exception{
        String prior=System.getProperty("prefers.reduced.motion");
        try{System.clearProperty("prefers.reduced.motion");SwingUtilities.invokeAndWait(()->{
            var owner=new JPanel(){@Override public boolean isShowing(){return true;}};var child=new JButton();owner.add(child);
            assertTrue(UiMotion.enabled(child));owner.putClientProperty("shed.caretAnimation",false);assertFalse(UiMotion.enabled(child));owner.putClientProperty("shed.caretAnimation",null);
            System.setProperty("prefers.reduced.motion","true");assertFalse(UiMotion.enabled(child));try(var pulse=new ChangePulse(owner)){pulse.flash(java.util.Set.of("entry"));assertFalse(pulse.running());}
            System.clearProperty("prefers.reduced.motion");owner.putClientProperty("prefers.reduced.motion",true);assertFalse(UiMotion.enabled(child));
        });}finally{if(prior==null)System.clearProperty("prefers.reduced.motion");else System.setProperty("prefers.reduced.motion",prior);}
    }
    @Test void tooltipDefaultsDelayTheFirstHintAndAllowImmediateAdjacentHints()throws Exception{
        SwingUtilities.invokeAndWait(()->{var tooltips=ToolTipManager.sharedInstance();int initial=tooltips.getInitialDelay(),reshow=tooltips.getReshowDelay(),dismiss=tooltips.getDismissDelay();try{UiMotion.installTooltips();assertEquals(450,tooltips.getInitialDelay());assertEquals(750,tooltips.getReshowDelay());assertEquals(10000,tooltips.getDismissDelay());}finally{tooltips.setInitialDelay(initial);tooltips.setReshowDelay(reshow);tooltips.setDismissDelay(dismiss);}});
    }
}
