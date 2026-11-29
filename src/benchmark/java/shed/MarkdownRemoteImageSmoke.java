package shed;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.View;
import javax.swing.text.html.ImageView;

/** Explicit live HTTPS capture of the actual README preview, without a desktop window. */
public final class MarkdownRemoteImageSmoke {
    private record ImageBounds(ImageView image,Rectangle bounds) { }
    private static void layout(Container container){container.doLayout();for(var child:container.getComponents())if(child instanceof Container nested)layout(nested);}
    private static void images(View view,Shape allocation,List<ImageBounds> result){
        if(view instanceof ImageView image)result.add(new ImageBounds(image,allocation.getBounds()));
        for(int i=0;i<view.getViewCount();i++){var child=view.getChildAllocation(i,allocation);if(child!=null)images(view.getView(i),child,result);}
    }
    private static void loadImages(View view){
        if(view instanceof ImageView image){image.setLoadsSynchronously(true);var loaded=new ImageIcon(image.getImage());if(loaded.getIconWidth()<20||loaded.getIconHeight()<10)throw new AssertionError("image view did not load");}
        for(int i=0;i<view.getViewCount();i++)loadImages(view.getView(i));
    }
    public static void main(String[] args)throws Exception {
        Path output=Path.of(args[0]).toAbsolutePath();Files.createDirectories(output.getParent());
        Path readme=Path.of(args[1]).toRealPath();var buffer=new FileBuffer(readme.toFile());
        var urls=List.of("https://img.shields.io/badge/shed_1.0-passing-dark_green",
            "https://img.shields.io/badge/shed_2.0-passing-green",
            "https://github.com/gongahkia/shed/actions/workflows/ci.yml/badge.svg",
            "https://phoenixnap.com/kb/wp-content/uploads/2021/12/java-installation-wizard-complete.png");
        var holder=new MarkdownPreviewPane[1];
        SwingUtilities.invokeAndWait(()->{
            SwingTextRendering.install();
            var area=new JTextArea();area.setDocument(buffer.getDocument());var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);
            holder[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->new Color(0x1f2328),href->{},()->{},()->false,()->true,source,null);
            holder[0].setSize(900,1000);layout(holder[0]);
        });
        var field=MarkdownPreviewPane.class.getDeclaredField("assets");field.setAccessible(true);var assets=(MarkdownPreviewAssets)field.get(holder[0]);
        var ready=new CompletableFuture<Void>();
        try{
            SwingUtilities.invokeAndWait(()->{
                var timer=new Timer(100,null);timer.addActionListener(event->{
                    boolean loaded=true;
                    for(String url:urls){var image=assets.resolveRemoteImage(url);if(image.state()==MarkdownPreviewAssets.RemoteImageResolution.State.FAILED){ready.completeExceptionally(new AssertionError("image failed: "+url));return;}loaded&=image.isAvailable();}
                    String html=holder[0].getHtml();
                    if(loaded&&holder[0].currentForAgent()&&!html.contains("[loading image:")&&!html.contains("[image failed"))ready.complete(null);
                });timer.start();ready.whenComplete((value,error)->SwingUtilities.invokeLater(timer::stop));
            });
            ready.get(45,TimeUnit.SECONDS);
            for(String url:urls){var image=ImageIO.read(Path.of(java.net.URI.create(assets.resolveRemoteImage(url).uri())).toFile());if(image==null)throw new AssertionError("undecodable image");System.out.println("PASS "+url+" "+image.getWidth()+"x"+image.getHeight());}
            SwingUtilities.invokeAndWait(()->{
                layout(holder[0]);var scroll=(JScrollPane)java.util.Arrays.stream(holder[0].getComponents()).filter(JScrollPane.class::isInstance).findFirst().orElseThrow();
                var editor=(JEditorPane)scroll.getViewport().getView();editor.getPreferredSize();loadImages(editor.getUI().getRootView(editor));
            });
            var settled=new CompletableFuture<Void>();SwingUtilities.invokeAndWait(()->{var timer=new Timer(250,event->settled.complete(null));timer.setRepeats(false);timer.start();});settled.get(3,TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(()->{
                try{
                    layout(holder[0]);var scroll=(JScrollPane)java.util.Arrays.stream(holder[0].getComponents()).filter(JScrollPane.class::isInstance).findFirst().orElseThrow();
                    var editor=(JEditorPane)scroll.getViewport().getView();var bar=scroll.getVerticalScrollBar();int maximum=bar.getMaximum()-bar.getVisibleAmount();
                    for(int y=0,index=0;;y=Math.min(maximum,y+850),index++){
                        bar.setValue(y);layout(holder[0]);var frame=new BufferedImage(scroll.getWidth(),scroll.getHeight(),BufferedImage.TYPE_INT_RGB);var graphics=frame.createGraphics();try{scroll.paint(graphics);}finally{graphics.dispose();}
                        ImageIO.write(frame,"png",output.getParent().resolve("page-"+index+".png").toFile());if(index==0)ImageIO.write(frame,"png",output.toFile());if(y==maximum)break;
                    }
                    var found=new ArrayList<ImageBounds>();images(editor.getUI().getRootView(editor),new Rectangle(0,0,editor.getWidth(),editor.getHeight()),found);
                    if(found.size()<5)throw new AssertionError("README images missing");
                    for(int i=0;i<3;i++){
                        var image=found.get(i);if(image.bounds().width<image.image().getPreferredSpan(View.X_AXIS)-1)throw new AssertionError("badge compressed: "+image);
                        for(int j=i+1;j<3;j++)if(image.bounds().intersects(found.get(j).bounds()))throw new AssertionError("badges overlap");
                        System.out.println("BADGE "+i+" "+image.bounds());
                    }
                    if(scroll.getHorizontalScrollBar().getMaximum()-scroll.getHorizontalScrollBar().getVisibleAmount()>1)throw new AssertionError("page-wide overflow");
                    if(!editor.getDocument().getText(0,editor.getDocument().getLength()).contains("Linux installer"))throw new AssertionError("README truncated");
                }catch(Exception error){throw new RuntimeException(error);}
            });
        }finally{ready.cancel(false);SwingUtilities.invokeAndWait(holder[0]::disposePreview);}
        System.out.println("SMOKE_PASS");
    }
}
