package shed;

import java.awt.Container;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.*;

/** Explicit native qualification; run only in a disposable home on a private display. */
public final class StartupLazyUiSmoke {
    private static <T>T edt(Callable<T> work)throws Exception{var task=new FutureTask<T>(work);SwingUtilities.invokeAndWait(task);return task.get();}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static <T extends java.awt.Component>T find(Container root,Class<T> type,String name){
        for(var child:root.getComponents()){
            if(type.isInstance(child)&&(name==null||name.equals(child.getName())||child instanceof AbstractButton b&&name.equals(b.getText())))return type.cast(child);
            if(child instanceof Container c){var result=find(c,type,name);if(result!=null)return result;}
        }return null;
    }
    private static void await(Callable<Boolean> condition)throws Exception{
        long deadline=System.nanoTime()+15_000_000_000L;
        while(!edt(condition)){if(System.nanoTime()>deadline)throw new AssertionError("UI condition timed out");Thread.sleep(20);}
    }
    public static void main(String[] args)throws Exception{
        Path file=Path.of(args[0]).toRealPath();var editor=edt(()->new Texteditor(new String[]{file.toString()}));
        try{
            await(()->!editor.stagedStartupPending&&editor.getCurrentBuffer().hasFilePath()&&file.equals(Path.of(editor.getCurrentBuffer().getFilePath()).toAbsolutePath()));
            edt(()->{
                var bar=editor.inlineFindBar;require(bar.getComponentCount()==0,"Find constructed at startup");bar.agentState();require(bar.getComponentCount()==0,"passive API read constructed Find");
                var popup=editor.writingArea.getComponentPopupMenu();require(popup.getComponentCount()==0,"context menu constructed at startup");
                editor.writingArea.select(0,4);popup.show(editor.writingArea,10,10);require(popup.getComponentCount()==10,"missing context actions");
                require(find(popup,JMenuItem.class,"Copy").isEnabled(),"selection action unavailable");popup.setVisible(false);
                editor.writingArea.setEditable(false);popup.show(editor.writingArea,10,10);require(!find(popup,JMenuItem.class,"Cut").isEnabled(),"read-only cut enabled");require(!find(popup,JMenuItem.class,"Paste").isEnabled(),"read-only paste enabled");popup.setVisible(false);editor.writingArea.setEditable(true);
                require(popup.getComponentCount()==10,"context actions duplicated");
                editor.writingArea.setCaretPosition(0);bar.showFind(new SearchPattern("safe",true,false,true));require(bar.isShowing(),"first Find hidden");require(bar.agentTarget("find.query") instanceof JTextField,"agent target missing");
                require(find(bar,JTextField.class,"find.query").getFont().equals(editor.resolveUiFont()),"Find font stale");return null;
            });
            await(()->"ready".equals(editor.inlineFindBar.agentState().get("phase")));
            edt(()->{
                var bar=editor.inlineFindBar;require(((Number)bar.agentState().get("matches")).intValue()==2,"Find results missing");
                bar.navigate(true);require(editor.writingArea.getCaretPosition()==11,"next match navigation");
                bar.showReplace("safe");find(bar,JTextField.class,"find.replacement").setText("clear");return null;
            });
            await(()->find(editor.inlineFindBar,JButton.class,"Replace All (2)")!=null&&find(editor.inlineFindBar,JButton.class,"Replace All (2)").isEnabled());
            edt(()->{find(editor.inlineFindBar,JButton.class,"Replace All (2)").doClick();return null;});
            await(()->editor.getCurrentBuffer().getContent().equals("clear first\nclear second\n"));
            edt(()->{
                editor.undoManager.undo();require(editor.getCurrentBuffer().getContent().equals("safe first\nsafe second\n"),"replacement undo changed");
                var bar=editor.inlineFindBar;bar.showGoToLine();find(bar,JTextField.class,"find.query").setText("2");find(bar,JTextField.class,"find.query").postActionEvent();require(editor.writingArea.getCaretPosition()==11,"go to line changed");require(!bar.isVisible(),"line bar did not close");
                var ui=editor.writingArea.getUI();var highlighter=editor.writingArea.getHighlighter();var source=editor.getCurrentBuffer().getContent();
                editor.toolWindowHost.showTab(ToolWindowHost.Tab.GIT);var sidebar=find(editor.toolWindowHost.rightDock(),JTextField.class,null);var sidebarUi=sidebar==null?null:sidebar.getUI();
                editor.toolWindowHost.showTab(ToolWindowHost.Tab.SEARCH);editor.toolWindowHost.showTab(ToolWindowHost.Tab.GIT);
                require(sidebar==null||sidebar.getUI()==sidebarUi,"unrelated sidebar delegate restyled");
                editor.toolWindowHost.showReport(ToolWindowHost.Tab.QUICKFIX,"Fixture report","report body");
                var report=find(editor.toolWindowHost,JTextArea.class,"tool.report.text");require(report!=null&&report.isShowing()&&!report.isEditable(),"first report missing");require(report.getFont().equals(editor.resolveEditorFont()),"report font stale");require(report.getForeground().equals(editor.configManager.getEditorForeground()),"report palette stale");
                require(ui==editor.writingArea.getUI()&&highlighter==editor.writingArea.getHighlighter(),"tool changed source rendering");require(source.equals(editor.getCurrentBuffer().getContent()),"tool changed source");
                editor.getCurrentBuffer().setModified(false);System.out.println("STARTUP_LAZY_UI_PASS");return null;
            });
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        edt(()->{editor.closeEditor();return null;});System.exit(0);
    }
}
