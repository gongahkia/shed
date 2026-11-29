package shed;

import java.awt.Color;
import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;

/** Explicit live HTTPS smoke for the README badges; no desktop window or arbitrary URL input. */
public final class MarkdownRemoteImageSmoke {
    private static void loadImages(javax.swing.text.View view){
        if(view instanceof javax.swing.text.html.ImageView image){image.setLoadsSynchronously(true);var loaded=new javax.swing.ImageIcon(image.getImage());if(loaded.getIconWidth()<20||loaded.getIconHeight()<10)throw new AssertionError("badge view did not load");}
        for(int i=0;i<view.getViewCount();i++)loadImages(view.getView(i));
    }
    public static void main(String[] args)throws Exception {
        var urls=List.of("https://img.shields.io/badge/shed_1.0-passing-dark_green",
            "https://img.shields.io/badge/shed_2.0-passing-green",
            "https://github.com/gongahkia/shed/actions/workflows/ci.yml/badge.svg");
        var completed=new CountDownLatch(urls.size());
        try(var assets=new MarkdownPreviewAssets(()->true,completed::countDown)){
            for(String url:urls)assets.resolveRemoteImage(url);
            if(!completed.await(45,TimeUnit.SECONDS))throw new AssertionError("image downloads timed out");
            for(String url:urls){
                var result=assets.resolveRemoteImage(url);
                if(!result.isAvailable())throw new AssertionError(url+": "+result.state());
                var image=ImageIO.read(Path.of(java.net.URI.create(result.uri())).toFile());
                if(image==null||image.getWidth()<1)throw new AssertionError("undecodable image");
                System.out.println("PASS "+url+" "+image.getWidth()+"x"+image.getHeight());
            }
            String input="";
            for(String url:urls)input+="![]("+url+") ";
            String html=MarkdownPreviewRenderer.render(input+"\n\n# Shed\n\nRemote README badges loaded.","Live remote images",new Font(Font.DIALOG,0,16),Color.WHITE,new Color(0x303642),assets,null);
            if(html.contains("blocked-image\">["))throw new AssertionError("image placeholder remains");
            Path output=Path.of(args[0]);Files.createDirectories(output.toAbsolutePath().getParent());
            SwingUtilities.invokeAndWait(()->{
                try{
                    var pane=new JEditorPane();pane.setEditorKit(new MarkdownPreviewHtmlKit());pane.setEditable(false);pane.setDocument(MarkdownPreviewHtmlKit.prepare(html));pane.setSize(900,250);
                    pane.getPreferredSize();loadImages(pane.getUI().getRootView(pane));pane.setSize(901,250);pane.setSize(900,250);
                    var image=new java.awt.image.BufferedImage(900,250,java.awt.image.BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();
                    try{pane.paint(graphics);}finally{graphics.dispose();}ImageIO.write(image,"png",output.toFile());
                }catch(Exception error){throw new RuntimeException(error);}
            });
        }
        System.out.println("SMOKE_PASS");
    }
}
