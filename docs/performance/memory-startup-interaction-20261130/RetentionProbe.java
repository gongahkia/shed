package shed;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.text.Segment;
public final class RetentionProbe {
 static <T>T edt(Callable<T> task)throws Exception{var f=new FutureTask<T>(task);SwingUtilities.invokeAndWait(f);return f.get();}
 static Object field(Object o,String n)throws Exception{var f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
 static Object surface(Texteditor e)throws Exception{var m=ToolWindowHost.class.getDeclaredMethod("existingSurface",ToolWindowHost.Tab.class);m.setAccessible(true);return m.invoke(e.toolWindowHost,ToolWindowHost.Tab.LANGUAGE);}
 static Object backing(String s)throws Exception{var f=String.class.getDeclaredField("value");f.setAccessible(true);return f.get(s);}
 static long sum(Set<Object> set){long n=0;for(Object x:set)n+=java.lang.reflect.Array.getLength(x);return n;}
 static void snapshot(Object n,Set<Object> bytes,int[] counts)throws Exception{if(n==null)return;counts[0]++;Object piece=field(n,"text");bytes.add(backing(piece instanceof String?(String)piece:(String)field(piece,"source")));snapshot(field(n,"left"),bytes,counts);snapshot(field(n,"right"),bytes,counts);}
 public static void main(String[] args)throws Exception{
  var e=edt(()->new Texteditor(new String[]{Path.of(args[0]).toRealPath().toString()}));
  try{
   long deadline=System.nanoTime()+30_000_000_000L;while(!edt(()->!e.stagedStartupPending&&e.getCurrentBuffer().hasFilePath())){if(System.nanoTime()>deadline)throw new AssertionError("timeout");Thread.sleep(20);}
   Thread.sleep(3000);System.gc();Thread.sleep(250);
   var row=edt(()->{
    var b=e.getCurrentBuffer();var r=new LinkedHashMap<String,Object>();var s=new Segment();s.setPartialReturn(true);b.getDocument().getText(0,1,s);
    r.put("pid",ProcessHandle.current().pid());r.put("characters",b.getDocument().getLength());r.put("gap_array_characters",s.array.length);r.put("undo_entries",((BoundedUndoManager)b.getUndoManager()).retainedEditCount());r.put("undo_estimated_bytes",((BoundedUndoManager)b.getUndoManager()).retainedBytes());
    var snapBytes=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());int[] counts={0};snapshot(field(b.textSnapshot(),"root"),snapBytes,counts);r.put("snapshot_piece_backing_bytes",sum(snapBytes));r.put("snapshot_nodes",counts[0]);
    var disk=field(b,"diskTextImage");var bytes=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());for(String n:List.of("rawText","text")){bytes.add(backing((String)field(disk,n)));}bytes.add(backing(b.getSavedContent()));r.put("disk_and_saved_unique_backing_bytes",sum(bytes));r.put("disk_and_saved_unique_arrays",bytes.size());bytes.addAll(snapBytes);r.put("combined_unique_text_backing_bytes",sum(bytes));
    var fg=SourceTextForeground.forArea(e.writingArea);r.put("cached_layouts",fg==null?0:((Map<?,?>)field(fg,"layouts")).size());r.put("cached_layout_characters",fg==null?0:field(fg,"cachedCharacters"));r.put("heap_used",ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());r.put("perf",e.perfService.report());return r;
   });System.out.println("RETENTION_READY "+MiniJson.stringify(row));System.out.flush();System.in.read();
   edt(()->{var fg=SourceTextForeground.forArea(e.writingArea);if(fg!=null){((Map<?,?>)field(fg,"layouts")).clear();var f=fg.getClass().getDeclaredField("cachedCharacters");f.setAccessible(true);f.setInt(fg,0);}return null;});System.gc();Thread.sleep(200);System.out.println("LAYOUT_CLEAR_HEAP "+ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
   edt(()->{
    var b=e.getCurrentBuffer();long revision=b.documentRevision();String before=b.getContent();boolean deferred=field(e.lspController,"managedLanguageSupport")==null;
    long firstUseStarted=System.nanoTime();e.toolWindowHost.showTab(ToolWindowHost.Tab.LANGUAGE);e.getRootPane().paintImmediately(e.getRootPane().getVisibleRect());double firstUseMillis=(System.nanoTime()-firstUseStarted)/1e6;var first=surface(e);
    if(!(first instanceof ManagedLanguageServicesPanel)||field(e.lspController,"managedLanguageSupport")==null)throw new AssertionError("language first use failed");
    e.toolWindowHost.showTab(ToolWindowHost.Tab.LANGUAGE);if(first!=surface(e))throw new AssertionError("language surface not reused");
    if(b.documentRevision()!=revision||!before.equals(b.getContent())||b.isModified())throw new AssertionError("language UI changed source");
    System.out.println("FIRST_LANGUAGE_USE_PASS deferred="+deferred+" painted_ms="+firstUseMillis);return null;
   });
  }finally{edt(()->{e.closeEditor();return null;});}System.exit(0);
 }
}
