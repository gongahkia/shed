package shed;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.zip.CRC32;
import javax.swing.*;
import javax.swing.text.PlainDocument;

/** Synthetic history and offscreen real source-view paints; no window, process, server or network. */
public final class EditPathProbe {
 static final com.sun.management.ThreadMXBean clock=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
 static long bytes(){return clock.getThreadAllocatedBytes(Thread.currentThread().threadId());}
 public static void main(String[] args)throws Exception{
  var rows=new ArrayList<Map<String,Object>>();
  for(int limit:new int[]{32,128,500,2000}){
   var doc=new PlainDocument();var history=new BoundedUndoManager(new UndoHistoryPolicy(limit,8*1024*1024));doc.addUndoableEditListener(history);
   for(int i=0;i<limit;i++)doc.insertString(doc.getLength(),"x",null);
   for(int i=0;i<25;i++){
    long allocated=bytes(),cpu=clock.getCurrentThreadCpuTime(),start=System.nanoTime();doc.insertString(doc.getLength(),"x",null);
    double ms=(System.nanoTime()-start)/1e6,cpuMs=(clock.getCurrentThreadCpuTime()-cpu)/1e6;allocated=bytes()-allocated;
    rows.add(Map.of("operation","undo-"+limit,"sample",i,"ms",ms,"cpu_ms",cpuMs,"allocated_bytes",allocated));
    if(history.retainedEditCount()!=limit||history.retainedBytes()!=66L*limit)throw new AssertionError("history accounting");
   }
   history.undo();history.redo();if(doc.getLength()!=limit+25)throw new AssertionError("history restoration");
  }
  var paint=new FutureTask<Void>(()->{
   for(String corpus:List.of("ascii","unicode"))for(double scale:new double[]{1,1.25,2}){
    StringBuilder text=new StringBuilder();for(int i=0;i<40;i++)text.append(corpus.equals("ascii")?"class Widget"+i+" { int value = 42; String text = \"hello\"; }":"行"+i+" café é 😀 👩‍💻 क्ष العربية אבג").append('\n');
    var area=new JTextArea(text.toString()){
     @Override protected void paintComponent(Graphics graphics){EditorUiController.applyEditorTextRenderingHints((Graphics2D)graphics);super.paintComponent(graphics);}
    };
    area.putClientProperty(SourcePlainView.SOURCE_PROPERTY,true);area.setUI(new WorkbenchStyle.TextAreaUI());
    area.setFont(new Font(Font.MONOSPACED,Font.PLAIN,19));area.setBackground(Color.WHITE);area.setForeground(Color.BLACK);area.setSize(900,400);area.getCaret().setVisible(false);
    var spans=List.of(new SyntaxSpan(0,text.length(),new Color(0x315fba)));SourceTextForeground.install(area,()->spans,List::of);
    var image=new BufferedImage((int)(900*scale),(int)(400*scale),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.scale(scale,scale);
    try{
     for(int i=-10;i<25;i++){
      long allocated=bytes(),cpu=clock.getCurrentThreadCpuTime(),start=System.nanoTime();area.paint(g);
      double ms=(System.nanoTime()-start)/1e6,cpuMs=(clock.getCurrentThreadCpuTime()-cpu)/1e6;allocated=bytes()-allocated;
      if(i>=0)rows.add(Map.of("operation","paint-"+corpus+"-"+scale,"sample",i,"ms",ms,"cpu_ms",cpuMs,"allocated_bytes",allocated));
     }
     int ink=0;var crc=new CRC32();for(int pixel:image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth())){if((pixel&0xffffff)!=0xffffff)ink++;crc.update(pixel>>>16);crc.update(pixel>>>8);crc.update(pixel);}
     if(ink<100)throw new AssertionError("blank source paint");
     rows.add(Map.of("operation","pixels-"+corpus+"-"+scale,"checksum",crc.getValue(),"ink_pixels",ink));
     if(!area.getText().equals(text.toString()))throw new AssertionError("paint changed source");
    }finally{g.dispose();}
   }return null;
  });SwingUtilities.invokeAndWait(paint);paint.get();
  System.out.println(MiniJson.stringify(Map.of("checks",Map.of("java",System.getProperty("java.runtime.version"),"os",System.getProperty("os.name"),"arch",System.getProperty("os.arch")),"samples",rows)));
 }
}
