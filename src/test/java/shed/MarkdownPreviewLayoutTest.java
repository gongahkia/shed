package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.*;
import javax.swing.text.html.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Full Swing document/layout/paint and live-source flows, without a native window. */
class MarkdownPreviewLayoutTest {
    @TempDir Path temporary;
    static void layout(Container root){root.doLayout();for(Component child:root.getComponents())if(child instanceof Container c)layout(c);}
    static void paint(JComponent root){var image=new BufferedImage(root.getWidth(),root.getHeight(),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();try{root.paint(g);}finally{g.dispose();}}
    static void settle()throws Exception{
        var ready=new CompletableFuture<Void>();SwingUtilities.invokeAndWait(()->{var timer=new Timer(400,e->ready.complete(null));timer.setRepeats(false);timer.start();});ready.get(4,TimeUnit.SECONDS);
    }
    static String trace(View view,java.awt.Shape allocation){
        String result="";
        if(view.getClass().getName().contains("BlockContent")||view.getClass().getName().contains("ScrollBlock"))result=" "+view.getClass().getSimpleName()+" pref="+view.getPreferredSpan(View.Y_AXIS)+" min="+view.getMinimumSpan(View.Y_AXIS)+" max="+view.getMaximumSpan(View.Y_AXIS)+" allocation="+(allocation==null?null:allocation.getBounds());
        for(int i=0;i<view.getViewCount();i++)result+=trace(view.getView(i),allocation==null?null:view.getChildAllocation(i,allocation));return result;
    }
    static List<ImageView> images(View root){var found=new ArrayList<ImageView>();if(root instanceof ImageView image)found.add(image);for(int i=0;i<root.getViewCount();i++)found.addAll(images(root.getView(i)));return found;}
    static JEditorPane html(String html)throws Exception{
        var kit=new MarkdownPreviewHtmlKit();var doc=kit.createDefaultDocument();kit.read(new StringReader(html),doc,0);
        var pane=new JEditorPane();pane.setEditorKit(kit);pane.setDocument(doc);return pane;
    }
    Path image(int width,int height)throws Exception{
        Path path=temporary.resolve("image-"+width+".png");var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(new Color(0x3388bb));g.fillRect(0,0,width,height);g.dispose();ImageIO.write(image,"png",path.toFile());return path;
    }
    @Test void codeBlockTextActuallyPaintsWithoutANativePeer()throws Exception{
        for(int leading:new int[]{0,100}){
            JScrollPane[] root={null};
            SwingUtilities.invokeAndWait(()->{try{
                var pane=html(MarkdownPreviewRenderer.renderBasic("<br>\n".repeat(leading)+"\n\n```\nVISIBLE CODE\n```","test",new Font(Font.DIALOG,0,18),Color.WHITE,new Color(0xdd2244),null));
                root[0]=new JScrollPane(pane);root[0].setSize(600,250);layout(root[0]);paint(root[0]);layout(root[0]);
            }catch(Exception e){throw new AssertionError(e);}});
            settle();
            SwingUtilities.invokeAndWait(()->{root[0].getVerticalScrollBar().setValue(root[0].getVerticalScrollBar().getMaximum());layout(root[0]);paint(root[0]);});
            settle();
            SwingUtilities.invokeAndWait(()->{
                layout(root[0]);var image=new BufferedImage(600,250,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();try{root[0].paint(g);}finally{g.dispose();}
                int ink=0;for(int y=0;y<250;y++)for(int x=0;x<600;x++){var c=new Color(image.getRGB(x,y));if(c.getRed()>100&&c.getGreen()<100&&c.getBlue()<150)ink++;}
                assertTrue(ink>20,"code text must paint after scrolling; leading="+leading+trace(((JEditorPane)root[0].getViewport().getView()).getUI().getRootView((JEditorPane)root[0].getViewport().getView()),new Rectangle(0,0,root[0].getViewport().getView().getWidth(),root[0].getViewport().getView().getHeight())));
            });
        }
    }
    @Test void imagesResizeWithTheViewportAndKeepTheirAspectRatio()throws Exception{
        Path image=image(600,300);JEditorPane[] pane={null};
        SwingUtilities.invokeAndWait(()->{try{pane[0]=html(MarkdownPreviewRenderer.renderBasic("<img src=\""+image.toUri()+"\" width=\"20%\">","test",null,null,null,null));pane[0].setSize(800,800);paint(pane[0]);}catch(Exception e){throw new AssertionError(e);}});
        settle();
        SwingUtilities.invokeAndWait(()->{
            var view=images(pane[0].getUI().getRootView(pane[0])).getFirst();float previous=0;
            for(int width:new int[]{400,800,1200}){
                pane[0].setSize(width,800);paint(pane[0]);float w=view.getPreferredSpan(View.X_AXIS),h=view.getPreferredSpan(View.Y_AXIS);
                assertEquals((width-52)*.2,w,2);assertEquals(2,w/h,.05);assertTrue(w>previous);previous=w;
            }
        });
    }
    @Test void wideCodeTablesLinksAndCachedRemoteBadgesStayInsideThePage()throws Exception{
        Path badge=image(160,24);
        try(var assets=new MarkdownPreviewAssets(()->true,()->{})){
            // exercise the approved remote-cache-to-render path without making an external request
            var field=MarkdownPreviewAssets.class.getDeclaredField("remoteImages");field.setAccessible(true);
            @SuppressWarnings("unchecked")var cache=(java.util.Map<String,String>)field.get(assets);cache.put("https://example.com/badge.png",badge.toUri().toString());
            String badges="![](https://example.com/badge.png) ".repeat(8);
            String table="|"+" Column |".repeat(30)+"\n|"+" --- |".repeat(30)+"\n|"+" value |".repeat(30);
            String markdown=badges+"\n\n[long link](https://example.com/"+"x".repeat(400)+")\n\n```\n"+"code".repeat(400)+"\n```\n\n"+table;
            JScrollPane[] outer={null};
            SwingUtilities.invokeAndWait(()->{try{
                outer[0]=new JScrollPane(html(MarkdownPreviewRenderer.render(markdown,"test",new Font(Font.DIALOG,0,16),Color.WHITE,Color.BLACK,assets,null)));
                outer[0].setSize(560,740);layout(outer[0]);paint(outer[0]);layout(outer[0]);
            }catch(Exception e){throw new AssertionError(e);}});
            settle();
            SwingUtilities.invokeAndWait(()->{
                for(int size:new int[]{13,20,26})for(int width:new int[]{360,560,900}){
                    try{((JEditorPane)outer[0].getViewport().getView()).setDocument(html(MarkdownPreviewRenderer.render(markdown,"test",new Font(Font.DIALOG,0,size),Color.WHITE,Color.BLACK,assets,null)).getDocument());}catch(Exception e){throw new AssertionError(e);}
                    outer[0].setSize(width,740);layout(outer[0]);paint(outer[0]);layout(outer[0]);paint(outer[0]);
                    var bar=outer[0].getHorizontalScrollBar();assertTrue(bar.getMaximum()-bar.getVisibleAmount()<=1,"page overflow at "+width+": "+(bar.getMaximum()-bar.getVisibleAmount()));
                    var nested=MarkdownPreviewUiTest.children(outer[0]).stream().filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast).toList();
                    assertTrue(nested.stream().anyMatch(p->p.getHorizontalScrollBar().getMaximum()>p.getHorizontalScrollBar().getVisibleAmount()+50),"wide blocks need their own horizontal scroll");
                }
            });
        }
    }
    @Test void liveSourceEditsRefreshThePreviewAndSettingsRemainExplicit()throws Exception{
        Path path=temporary.resolve("live.md");Files.writeString(path,"# Original\n\n"+"paragraph\n\n".repeat(100));
        var source=new FileBuffer(path.toFile());MarkdownPreviewPane[] preview={null};var opened=new java.util.concurrent.atomic.AtomicInteger();
        var focused=new java.util.concurrent.atomic.AtomicInteger();var keys=new java.util.concurrent.atomic.AtomicInteger();var link=new java.util.concurrent.atomic.AtomicReference<String>();
        SwingUtilities.invokeAndWait(()->{
            var text=new JTextArea();text.setDocument(source.getDocument());var sourcePane=new EditorPane(text,null,new JScrollPane(text),new SearchManager(text));
            preview[0]=new MarkdownPreviewPane(source,()->new Font(Font.DIALOG,0,16),()->Color.WHITE,()->Color.BLACK,link::set,focused::incrementAndGet,()->false,()->false,sourcePane,new java.awt.event.KeyAdapter(){@Override public void keyPressed(java.awt.event.KeyEvent event){keys.incrementAndGet();}});
            preview[0].imageSettings(opened::incrementAndGet);preview[0].setSize(600,740);layout(preview[0]);paint(preview[0]);
            assertTrue(preview[0].getHtml().contains("Original"));source.setContent("# Updated\n\n3. Continue\n\n```\n"+java.util.stream.IntStream.range(0,64).mapToObj(i->"row "+i).collect(java.util.stream.Collectors.joining("\n"))+"\n```\n\n| Name | Link |\n|---|---|\n|one|[Go](https://example.com)|\n\n"+"paragraph\n\n".repeat(100));
        });
        try{
            settle();SwingUtilities.invokeAndWait(()->{
                assertTrue(preview[0].getHtml().contains("Updated"));assertTrue(preview[0].getHtml().contains("start=\"3\""));assertTrue(preview[0].currentForAgent());
                layout(preview[0]);paint(preview[0]);
                var code=MarkdownPreviewUiTest.children(preview[0]).stream().filter(JEditorPane.class::isInstance).map(JEditorPane.class::cast).filter(p->"Markdown code block".equals(p.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();
                try{assertEquals(64,code.getDocument().getText(0,code.getDocument().getLength()).lines().filter(line->line.startsWith("row ")).count(),"chunked HTML updates must retain every code line");}catch(Exception error){throw new AssertionError(error);}
                var nested=MarkdownPreviewUiTest.children(preview[0]).stream().filter(JEditorPane.class::isInstance).map(JEditorPane.class::cast).filter(p->"Markdown table".equals(p.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();
                for(var listener:nested.getFocusListeners())listener.focusGained(new java.awt.event.FocusEvent(nested,java.awt.event.FocusEvent.FOCUS_GAINED));
                assertTrue(focused.get()>0);for(var listener:nested.getFocusListeners())listener.focusLost(new java.awt.event.FocusEvent(nested,java.awt.event.FocusEvent.FOCUS_LOST));
                for(var listener:nested.getKeyListeners())listener.keyPressed(new java.awt.event.KeyEvent(nested,java.awt.event.KeyEvent.KEY_PRESSED,0,0,java.awt.event.KeyEvent.VK_F6,java.awt.event.KeyEvent.CHAR_UNDEFINED));
                assertEquals(1,keys.get());
                try{nested.fireHyperlinkUpdate(new javax.swing.event.HyperlinkEvent(nested,javax.swing.event.HyperlinkEvent.EventType.ACTIVATED,new java.net.URI("https://example.com").toURL(),"https://example.com"));}catch(Exception error){throw new AssertionError(error);}
                assertEquals("https://example.com",link.get());
                var button=(JButton)MarkdownPreviewUiTest.children(preview[0]).stream().filter(c->"markdown.imageSettings".equals(c.getName())).findFirst().orElseThrow();
                assertEquals(0,opened.get());button.doClick();assertEquals(1,opened.get());
                for(Component c:MarkdownPreviewUiTest.children(preview[0]))if(c instanceof JScrollPane scroll&&c.getParent()==preview[0]&&scroll.getViewport().getView() instanceof JEditorPane){var bar=scroll.getVerticalScrollBar();bar.setValue(bar.getMaximum());assertTrue(bar.getValue()>0);paint(preview[0]);}
            });
        }finally{SwingUtilities.invokeAndWait(()->preview[0].disposePreview());}
    }
}
