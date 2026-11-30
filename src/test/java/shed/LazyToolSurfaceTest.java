package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class LazyToolSurfaceTest {
    @Test void hiddenRefreshAndDisposalDoNotConstructControls()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var calls=new AtomicInteger();var lazy=new LazyToolSurface(()->{calls.incrementAndGet();throw new AssertionError("hidden surface constructed");},s->{});
            var placeholder=lazy.component();lazy.refresh();lazy.refreshAppearance();assertNull(lazy.peek());assertEquals(0,calls.get());
            lazy.close();lazy.close();assertSame(placeholder,lazy.component());assertThrows(IllegalStateException.class,lazy::get);
        });
    }
    @Test void firstUseMountsOnceAndRetainsStateAndLifecycle()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var created=new AtomicInteger();var styled=new AtomicInteger();var refreshed=new AtomicInteger();var disposed=new AtomicInteger();var panel=new JPanel();
            var actual=new ToolWindowHost.ToolSurface(){public JPanel component(){return panel;}public void refresh(){refreshed.incrementAndGet();}public void close(){disposed.incrementAndGet();}};
            var lazy=new LazyToolSurface(()->{created.incrementAndGet();return actual;},s->{assertSame(actual,s);styled.incrementAndGet();});
            var placeholder=lazy.component();assertSame(actual,lazy.get());panel.putClientProperty("state","retained");assertSame(actual,lazy.get());assertSame(placeholder,panel.getParent());assertEquals("retained",lazy.get().component().getClientProperty("state"));
            lazy.refresh();assertEquals(1,created.get());assertEquals(1,styled.get());assertEquals(1,refreshed.get());lazy.close();lazy.close();assertEquals(1,disposed.get());
        });
    }
}
