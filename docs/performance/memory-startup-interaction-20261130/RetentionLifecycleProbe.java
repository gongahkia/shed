package shed;
import java.nio.file.Path;
import java.util.*;
import javax.swing.text.Segment;
public final class RetentionLifecycleProbe {
 static Object field(Object o,String n)throws Exception{var f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
 static Object backing(String s)throws Exception{var f=String.class.getDeclaredField("value");f.setAccessible(true);return f.get(s);}
 static void tree(Object n,Set<Object> arrays)throws Exception{if(n==null)return;Object p=field(n,"text");arrays.add(backing(p instanceof String?(String)p:(String)field(p,"source")));tree(field(n,"left"),arrays);tree(field(n,"right"),arrays);}
 static Map<String,Object> measure(FileBuffer b,String stage)throws Exception{
  var arrays=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());tree(field(b.textSnapshot(),"root"),arrays);
  var image=field(b,"diskTextImage");arrays.add(backing((String)field(image,"text")));arrays.add(backing((String)field(image,"rawText")));arrays.add(backing(b.getSavedContent()));long bytes=0;for(Object a:arrays)bytes+=java.lang.reflect.Array.getLength(a);
  var text=new Segment();text.setPartialReturn(true);b.getDocument().getText(0,1,text);
  return Map.of("stage",stage,"characters",b.getDocument().getLength(),"unique_essential_text_bytes",bytes,"gap_array_characters",text.array.length,"undo_estimated_bytes",((BoundedUndoManager)b.getUndoManager()).retainedBytes());
 }
 public static void main(String[] args)throws Exception{
  var b=new FileBuffer(Path.of(args[0]).toFile());
  b.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
   public void insertUpdate(javax.swing.event.DocumentEvent e){b.applyDocumentChange(e);}
   public void removeUpdate(javax.swing.event.DocumentEvent e){b.applyDocumentChange(e);}
   public void changedUpdate(javax.swing.event.DocumentEvent e){b.applyDocumentChange(e);}
  });var rows=new ArrayList<Map<String,Object>>();rows.add(measure(b,"loaded"));
  b.getDocument().insertString(0,"x",null);b.save();rows.add(measure(b,"one_edit_and_save"));
  b.getDocument().remove(0,b.getDocument().getLength()-10);b.save();rows.add(measure(b,"large_delete_and_save"));
  if(b.getContent().length()!=10||!b.getContent().equals(b.textSnapshot().text())||!b.getContent().equals(java.nio.file.Files.readString(Path.of(args[0]))))throw new AssertionError("wrong saved length");System.out.println(MiniJson.stringify(rows));
 }
}
