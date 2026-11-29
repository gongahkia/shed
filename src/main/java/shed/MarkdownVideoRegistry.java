package shed;

import java.io.File;
import java.util.*;
import java.util.function.*;
import javax.swing.*;
import javax.swing.text.*;
import javax.swing.text.html.*;

/** Preview-owned players survive unchanged media markup across document refreshes. */
final class MarkdownVideoRegistry implements AutoCloseable {
    private final Map<String,MarkdownVideoPanel> panels=new HashMap<>();
    private final Supplier<File> document;private final BooleanSupplier remote;private final Consumer<String> open;private final Runnable activate;
    private boolean rebinding,closed;
    MarkdownVideoRegistry(Supplier<File> document,BooleanSupplier remote,Consumer<String> open,Runnable activate){this.document=document;this.remote=remote;this.open=open;this.activate=activate;}
    static boolean isVideo(Element element){Object value=element.getAttributes().getAttribute(HTML.Attribute.CLASS);return "video-card".equals(value)||"video-card-muted".equals(value);}
    private static String source(Element element){var iterator=((HTMLDocument)element.getDocument()).getIterator(HTML.Tag.A);while(iterator.isValid()){if(iterator.getStartOffset()>=element.getStartOffset()&&iterator.getStartOffset()<element.getEndOffset())return String.valueOf(iterator.getAttributes().getAttribute(HTML.Attribute.HREF));iterator.next();}return "";}
    private static Map<Element,String> entries(Document document){
        var result=new LinkedHashMap<Element,String>();var counts=new HashMap<String,Integer>();var iterator=new ElementIterator(document);
        for(var element=iterator.first();element!=null;element=iterator.next())if(isVideo(element)){
            String source=source(element);if(source.isBlank())continue;String key=source+"#"+counts.merge(source,1,Integer::sum);result.put(element,key);
        }return result;
    }
    MarkdownVideoPanel panel(Element element){
        String key=entries(element.getDocument()).get(element);if(key==null||closed)throw new IllegalStateException("Video is no longer in this preview");
        return panels.computeIfAbsent(key,k->{
            String source=source(element);boolean muted="video-card-muted".equals(element.getAttributes().getAttribute(HTML.Attribute.CLASS));
            var panel=new MarkdownVideoPanel(source,document.get(),remote,muted,open,()->{activate.run();for(var other:panels.values())if(other!=panels.get(k))other.pause();});
            panel.putClientProperty("shed.videoRebinding",(BooleanSupplier)()->rebinding);return panel;
        });
    }
    void begin(Document document){rebinding=true;var retained=new HashSet<>(entries(document).values());var iterator=panels.entrySet().iterator();while(iterator.hasNext()){var entry=iterator.next();if(!retained.contains(entry.getKey())){entry.getValue().close();iterator.remove();}}}
    void end(){SwingUtilities.invokeLater(()->{rebinding=false;visibilityChanged();});}
    void visibilityChanged(){if(!rebinding)for(var panel:panels.values())panel.visibilityChanged();}
    int size(){return panels.size();}
    @Override public void close(){closed=true;for(var panel:panels.values())panel.close();panels.clear();}
}
