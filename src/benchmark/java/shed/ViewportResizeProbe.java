package shed;
import java.awt.event.ComponentEvent;
import java.nio.file.Path;
import java.util.concurrent.*;
import javax.swing.*;

/** Private-display resize lifecycle regression; source and editor delegates must survive. */
public final class ViewportResizeProbe {
    static <T>T edt(Callable<T> work)throws Exception{var t=new FutureTask<T>(work);SwingUtilities.invokeAndWait(t);return t.get();}
    public static void main(String[] args)throws Exception{
        Path file=Path.of(args[0]).toRealPath();var e=edt(()->new Texteditor(new String[]{file.toString()}));
        try{
            long deadline=System.nanoTime()+30_000_000_000L;
            while(!edt(()->!e.stagedStartupPending&&e.getCurrentBuffer().hasFilePath())){if(System.nanoTime()>deadline)throw new AssertionError("startup");Thread.sleep(20);}
            Thread.sleep(500);
            boolean scheduled=edt(()->{
                var field=SyntaxUiController.class.getDeclaredField("syntaxHighlightTimer");field.setAccessible(true);var timer=(Timer)field.get(e.syntaxUiController);if(timer!=null)timer.stop();
                var viewport=e.getActivePane().getScrollPane().getViewport();var event=new ComponentEvent(viewport,ComponentEvent.COMPONENT_RESIZED);
                for(var listener:viewport.getComponentListeners())listener.componentResized(event);
                timer=(Timer)field.get(e.syntaxUiController);return timer!=null&&timer.isRunning();
            });
            System.out.println("SYNTAX_RESIZE_SCHEDULED "+scheduled);
            var document=edt(()->e.writingArea.getDocument());var ui=edt(()->e.writingArea.getUI());var text=edt(()->e.getCurrentBuffer().getContent());
            int previous=0;
            for(int[] size:new int[][]{{720,480},{1280,820},{800,600},{1200,760}}){
                var lookup=new ProcessBuilder("xdotool","search","--onlyvisible","--pid",Long.toString(ProcessHandle.current().pid())).start();String id=new String(lookup.getInputStream().readAllBytes()).trim().split("\\s+")[0];if(lookup.waitFor()!=0)throw new AssertionError("native window lookup");
                var resize=new ProcessBuilder("xdotool","windowsize",id,Integer.toString(size[0]),Integer.toString(size[1])).start();if(resize.waitFor()!=0)throw new AssertionError("native resize");Thread.sleep(300);
                edt(()->{var insets=e.getInsets();if(e.getWidth()!=size[0]||e.getHeight()!=size[1]||e.getRootPane().getWidth()!=size[0]-insets.left-insets.right||e.getContentPane().getWidth()!=e.getRootPane().getWidth())throw new AssertionError("frame/content bounds stale");return null;});
                int width=edt(()->e.getActivePane().getScrollPane().getViewport().getWidth());if(width==previous)throw new AssertionError("viewport extent stale");previous=width;
                edt(()->{if(e.writingArea.getDocument()!=document||e.writingArea.getUI()!=ui||!e.getCurrentBuffer().getContent().equals(text))throw new AssertionError("resize replaced source state");return null;});
            }
            System.out.println("VIEWPORT_RESIZE_PASS");
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
        edt(()->{e.closeEditor();return null;});System.exit(0);
    }
}
