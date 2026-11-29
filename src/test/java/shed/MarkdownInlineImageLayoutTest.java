package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.View;
import javax.swing.text.html.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MarkdownInlineImageLayoutTest {
    @TempDir Path temporary;
    record ImageBounds(ImageView view,Rectangle bounds) { }
    private static void images(View view,Shape allocation,java.util.List<ImageBounds> found){
        if(view instanceof ImageView image)found.add(new ImageBounds(image,allocation.getBounds()));
        for(int i=0;i<view.getViewCount();i++){var child=view.getChildAllocation(i,allocation);if(child!=null)images(view.getView(i),child,found);}
    }
    private static void paint(JEditorPane pane){var image=new BufferedImage(pane.getWidth(),pane.getHeight(),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();try{pane.paint(g);}finally{g.dispose();}}
    @Test void adjacentLinkedBadgesReserveTheirPaintedWidthAfterAsyncLoadAndResize()throws Exception{
        var colors=new Color[]{Color.RED,Color.GREEN,Color.BLUE};String source="";
        for(int i=0;i<3;i++){
            Path path=temporary.resolve("badge"+i+".png");var image=new BufferedImage(i==2?183:108,20,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(colors[i]);g.fillRect(0,0,image.getWidth(),20);g.dispose();ImageIO.write(image,"png",path.toFile());
            source+="[![](badge"+i+".png)](https://example.com/"+i+")\n";
        }
        String html=MarkdownPreviewRenderer.renderBasic(source+"\n# Following heading", "Badges",new Font(Font.DIALOG,0,16),Color.WHITE,Color.BLACK,temporary.resolve("README.md").toFile());
        var holder=new JEditorPane[1];
        SwingUtilities.invokeAndWait(()->{try{
            var pane=new JEditorPane();pane.setEditorKit(new MarkdownPreviewHtmlKit());pane.setText(html);pane.setSize(900,400);holder[0]=pane;paint(pane);
            var views=new ArrayList<ImageBounds>();images(pane.getUI().getRootView(pane),new Rectangle(0,0,900,400),views);
            for(var view:views)new ImageIcon(view.view().getImage());
        }catch(Exception error){throw new AssertionError(error);}});
        for(int width:new int[]{900,400,200,900}){
            SwingUtilities.invokeAndWait(()->{holder[0].setSize(width,400);paint(holder[0]);});
            var ready=new java.util.concurrent.CompletableFuture<Void>();SwingUtilities.invokeAndWait(()->{var timer=new Timer(150,e->ready.complete(null));timer.setRepeats(false);timer.start();});ready.get(3,java.util.concurrent.TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(()->{
                var pane=holder[0];paint(pane);var views=new ArrayList<ImageBounds>();images(pane.getUI().getRootView(pane),new Rectangle(pane.getInsets().left,pane.getInsets().top,width-pane.getInsets().left-pane.getInsets().right,400-pane.getInsets().top-pane.getInsets().bottom),views);assertEquals(3,views.size());
                if(width==900)for(var view:views)assertTrue(view.bounds().width>=view.view().getPreferredSpan(View.X_AXIS)-1,"wide viewport must reserve the natural badge width: "+view);
                var frame=new BufferedImage(width,400,BufferedImage.TYPE_INT_RGB);var graphics=frame.createGraphics();try{pane.paint(graphics);}finally{graphics.dispose();}
                for(int y=0;y<400;y++)for(int x=0;x<width;x++)for(int i=0;i<3;i++)if(frame.getRGB(x,y)==colors[i].getRGB())assertTrue(views.get(i).bounds().contains(x,y),"image ink at "+x+","+y+" escaped "+views.get(i).bounds());
                if(width==900)for(int i=0;i<2;i++)assertTrue(views.get(i+1).bounds().x>views.get(i).bounds().getMaxX(),"source whitespace must separate badges");
                for(int i=0;i<3;i++)for(int j=i+1;j<3;j++)assertFalse(views.get(i).bounds().intersects(views.get(j).bounds()),"badges overlap at width "+width+": "+views);
            });
        }
    }
}
