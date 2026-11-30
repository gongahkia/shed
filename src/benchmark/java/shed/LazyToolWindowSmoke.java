package shed;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

/** Explicit virtual-display qualification of first use and restored tool selection. */
public final class LazyToolWindowSmoke {
    private static <T>T edt(Callable<T> work)throws Exception{var task=new FutureTask<T>(work);SwingUtilities.invokeAndWait(task);return task.get();}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    @SuppressWarnings("unchecked") private static Map<ToolWindowHost.Tab,ToolWindowHost.ToolSurface> surfaces(ToolWindowHost host)throws Exception{
        var field=ToolWindowHost.class.getDeclaredField("surfaces");field.setAccessible(true);return (Map<ToolWindowHost.Tab,ToolWindowHost.ToolSurface>)field.get(host);
    }
    public static void main(String[] args)throws Exception{
        Path file=Path.of(args[0]).toRealPath();Texteditor editor=edt(()->new Texteditor(new String[]{file.toString()}));
        try{
            long deadline=System.nanoTime()+30_000_000_000L;
            while(!edt(()->editor.getCurrentBuffer()!=null&&editor.getCurrentBuffer().hasFilePath()&&file.equals(Path.of(editor.getCurrentBuffer().getFilePath()).toAbsolutePath()))){if(System.nanoTime()>deadline)throw new AssertionError("source readiness");Thread.sleep(20);}
            edt(()->{
                var tools=surfaces(editor.toolWindowHost);require(tools.values().stream().allMatch(t->((LazyToolSurface)t).peek()==null),"hidden tools initialized during startup");
                var buffer=editor.getCurrentBuffer();String text=buffer.getContent();long revision=buffer.documentRevision();
                for(var tab:ToolWindowHost.Tab.values()){
                    long start=System.nanoTime();editor.toolWindowHost.showTab(tab);var actual=((LazyToolSurface)tools.get(tab)).peek();require(actual!=null,"missing first use: "+tab);require(actual.component().isShowing(),"hidden first use: "+tab);
                    actual.component().putClientProperty("qualification.state",tab.name());editor.toolWindowHost.showTab(tab);require(actual==((LazyToolSurface)tools.get(tab)).peek(),"tool recreated: "+tab);require(tab.name().equals(actual.component().getClientProperty("qualification.state")),"state lost");
                    System.out.printf(java.util.Locale.ROOT,"FIRST_USE %s %.3fms%n",tab,(System.nanoTime()-start)/1e6);
                }
                editor.toolWindowHost.showReport(ToolWindowHost.Tab.QUICKFIX,"Fixture report","verified report text");
                editor.toolWindowHost.showTab(ToolWindowHost.Tab.QUICKFIX);
                require(((LazyToolSurface)tools.get(ToolWindowHost.Tab.QUICKFIX)).peek().component().isShowing(),"report did not return to primary controls");
                editor.toolWindowHost.showTab(ToolWindowHost.Tab.DEBUG);
                var detach=ToolWindowHost.class.getDeclaredMethod("detachSelected");detach.setAccessible(true);detach.invoke(editor.toolWindowHost);
                var debugger=((LazyToolSurface)tools.get(ToolWindowHost.Tab.DEBUG)).peek();
                require(SwingUtilities.getWindowAncestor(debugger.component()) instanceof javax.swing.JDialog,"detached tool lost its controls");
                editor.toolWindowHost.reattachAll();require(SwingUtilities.getWindowAncestor(debugger.component())==editor,"reattached tool lost its controls");
                require(editor.toolWindowHost.agentSurfaces().size()==ToolWindowHost.Tab.values().length,"agent catalog omitted tools");require(text.equals(buffer.getContent())&&revision==buffer.documentRevision()&&!buffer.isModified(),"tool creation changed source");return null;
            });
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        Texteditor restored=edt(()->new Texteditor(new String[0]));
        try{
            edt(()->{var host=restored.toolWindowHost;host.restoreWorkbench(Map.of("selected","LANGUAGE","visible",true,"bottomVisible",true,"rightVisible",false));require(((LazyToolSurface)surfaces(host).get(ToolWindowHost.Tab.LANGUAGE)).peek()!=null,"restored visible tab was not initialized");require(host.isSelected(ToolWindowHost.Tab.LANGUAGE),"restored tab not selected");return null;});
            System.out.println("LAZY_TOOL_WINDOWS_PASS");
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        finally{edt(()->{restored.closeEditor();editor.closeEditor();return null;});}
        System.exit(0);
    }
}
