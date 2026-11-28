package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;

/** Opt-in offscreen visual evidence; no native window, process, remote image or browser. */
class MarkdownPreviewAuditTest {
    private static void layout(Container root){root.doLayout();for(Component child:root.getComponents())if(child instanceof Container c)layout(c);}
    @Test void captureReadmeAtSuccessiveScrollPositions()throws Exception{
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("shed.markdown.audit"));
        Path output=Path.of("target/markdown-preview-audit").toAbsolutePath();Files.createDirectories(output);
        try(var paths=Files.list(output)){for(Path path:paths.filter(p->p.getFileName().toString().matches("(?:readme-.*\\.png|layout-.*\\.txt)")).toList())Files.delete(path);}
        for(boolean dark:new boolean[]{false,true})for(int fontSize:new int[]{13,20})for(int width:new int[]{560,900}){
            String suffix=(dark?"dark-":"")+(fontSize==13?"":"zoom-")+width;
            MarkdownPreviewPane[] pane={null};JScrollPane[] scroll={null};
            var source=new FileBuffer(Path.of("README.md").toFile());
            SwingUtilities.invokeAndWait(()->{
                SwingTextRendering.install();
                var area=new JTextArea(source.getContent());
                var editorPane=new EditorPane(area,null,new JScrollPane(area),new SearchManager(area));
                pane[0]=new MarkdownPreviewPane(source,()->new Font(Font.DIALOG,Font.PLAIN,fontSize),()->new Color(dark?0x20242B:0xFAFAFC),()->new Color(dark?0xEEEEEE:0x303642),s->{},()->{},()->false,()->false,editorPane,new java.awt.event.KeyAdapter(){});
                pane[0].setSize(width,740);layout(pane[0]);layout(pane[0]);
                scroll[0]=(JScrollPane)java.util.Arrays.stream(pane[0].getComponents()).filter(JScrollPane.class::isInstance).findFirst().orElseThrow();
            });
            try{
                // let local Swing image views complete their asynchronous image notifications
                var ready=new java.util.concurrent.CompletableFuture<Void>();
                SwingUtilities.invokeAndWait(()->{var timer=new Timer(500,e->ready.complete(null));timer.setRepeats(false);timer.start();});
                ready.get(3,java.util.concurrent.TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(()->{
                    try{
                        layout(pane[0]);var bar=scroll[0].getVerticalScrollBar();int max=bar.getMaximum()-bar.getVisibleAmount();
                        assertTrue(max>0,"README must span more than one viewport");
                        for(int y=0,index=0;;y=Math.min(max,y+600),index++){
                            bar.setValue(y);layout(pane[0]);var image=new BufferedImage(width,740,BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();
                            try{pane[0].paint(graphics);}finally{graphics.dispose();}
                            ImageIO.write(image,"png",output.resolve("readme-"+suffix+"-"+index+".png").toFile());
                            if(y==max)break;
                        }
                        Files.writeString(output.resolve("layout-"+suffix+".txt"),"viewport="+scroll[0].getViewport().getExtentSize()+"\nview="+scroll[0].getViewport().getViewSize()+"\nverticalRange="+max+"\nremoteImages=false\n");
                    }catch(Exception error){throw new AssertionError(error);}
                });
            }finally{SwingUtilities.invokeAndWait(()->pane[0].disposePreview());}
        }
    }
}
