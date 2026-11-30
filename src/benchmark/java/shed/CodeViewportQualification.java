package shed;
import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.concurrent.*;
import javax.swing.*;

/** Actual private-display code scrolling/edit/undo qualification on either revision. */
public final class CodeViewportQualification {
    static <T>T edt(Callable<T> work)throws Exception{var task=new FutureTask<T>(work);SwingUtilities.invokeAndWait(task);return task.get();}
    static void waitFor(Callable<Boolean> ready)throws Exception{long deadline=System.nanoTime()+30_000_000_000L;while(!edt(ready)){if(System.nanoTime()>deadline)throw new AssertionError("code viewport convergence timed out");Thread.sleep(20);}}
    static void reveal(Texteditor e,int offset)throws Exception{edt(()->{e.writingArea.setCaretPosition(offset);var bounds=e.writingArea.modelToView2D(offset);e.writingArea.scrollRectToVisible(new Rectangle((int)bounds.getX(),(int)bounds.getY(),20,40));return null;});}
    static boolean colored(Texteditor e,int offset,java.awt.Color color){return e.syntaxForegroundSpans.stream().anyMatch(s->s.start<=offset&&s.end>offset&&s.color.equals(color));}
    public static void main(String[] args)throws Exception{
        var e=edt(()->new Texteditor(new String[]{Path.of(args[0]).toRealPath().toString()}));
        try{
            waitFor(()->!e.stagedStartupPending&&e.getCurrentBuffer().hasFilePath());String original=edt(()->e.getCurrentBuffer().getContent());
            int target=original.lastIndexOf("class Widget");if(target<0)throw new AssertionError("invalid fixture");reveal(e,target);
            waitFor(()->colored(e,target,e.configManager.getSyntaxKeywordColor()));
            for(int n=0;n<5;n++){reveal(e,target-73*100);reveal(e,target);Thread.sleep(150);}
            edt(()->{e.writingArea.insert("/*\n",0);return null;});reveal(e,target+3);
            waitFor(()->colored(e,target+3,e.configManager.getSyntaxCommentColor()));
            edt(()->{e.undoManager.undo();return null;});reveal(e,target);
            waitFor(()->colored(e,target,e.configManager.getSyntaxKeywordColor()));
            edt(()->{if(!e.getCurrentBuffer().getContent().equals(original))throw new AssertionError("undo lost source");e.getCurrentBuffer().setModified(false);return null;});
            System.out.println("CODE_VIEWPORT_PASS\n"+edt(()->e.perfService.report()));
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        edt(()->{e.closeEditor();return null;});System.exit(0);
    }
}
