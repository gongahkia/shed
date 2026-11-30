package shed;
import java.lang.management.ManagementFactory;
import java.util.*;
public final class ColdLexerProbe {
 public static void main(String[] args)throws Exception{
  String value="class Widget { String value = \"text\"; int count = 42; } // comment\n".repeat(150000);
  var text=VersionedTextSnapshot.of(value);var grammar=new GrammarHighlightService();var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();var rows=new ArrayList<Map<String,Object>>();
  var expected=grammar.highlightViewport(value,FileType.JAVA,text.length()-4096,text.length());
  for(int i=0;i<30;i++){
   var cache=new GrammarHighlightService.LexicalCache(FileType.JAVA);long generation=cache.bind(text);long bytes=bean.getThreadAllocatedBytes(Thread.currentThread().threadId()),start=System.nanoTime();
   var result=grammar.highlightCached(text,text.length()-4096,text.length(),cache,generation,()->false);
   double ms=(System.nanoTime()-start)/1e6;long allocated=bean.getThreadAllocatedBytes(Thread.currentThread().threadId())-bytes;
   if(!result.tokens().equals(expected))throw new AssertionError("cold lexical output differs");
   rows.add(Map.of("sample",i,"ms",ms,"allocated_bytes",allocated));
  }
  System.out.println(MiniJson.stringify(rows));
 }
}
