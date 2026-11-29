package shed;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;

/** Offscreen parse/installation/paint timings. Never opens a native window or performs I/O. */
public final class MarkdownPreviewSpeedProbe {
    public static void main(String[] args) throws Exception {
        for (String kind : new String[]{"prose","code","table"}) for (int kib : new int[]{16,64,256,1024}) {
            String unit = switch(kind) {
                case "code" -> "```java\n" + "String name = example(); // bounded source line\n".repeat(40) + "```\n\n";
                case "table" -> "| Name | Value |\n| --- | --- |\n" + "| example | A **formatted** value |\n".repeat(30)+"\n";
                default -> "## Section\n\nA paragraph with **bold**, *emphasis*, `code` and a [link](https://example.com).\n\n";
            };
            String source = unit.repeat(Math.max(1,kib*1024/unit.length()))+"\n\nEnd of preview benchmark.\n";
            for (int sample=0;sample<3;sample++) {
                long start=System.nanoTime();
                String html=MarkdownPreviewRenderer.renderBasic(source,"Speed",new Font(Font.DIALOG,Font.PLAIN,13),Color.WHITE,Color.BLACK,null);
                double render=(System.nanoTime()-start)/1e6;
                var kit=new MarkdownPreviewHtmlKit();var prepared=kit.createDefaultDocument();
                long beforeParse=System.nanoTime();
                if(args.length>0)prepared=MarkdownPreviewHtmlKit.prepare(html);
                double parse=(System.nanoTime()-beforeParse)/1e6;
                var preparedDocument=prepared;
                double[] times=new double[2];
                SwingUtilities.invokeAndWait(()->{
                    var pane=new JEditorPane();pane.setEditorKit(new MarkdownPreviewHtmlKit());pane.setEditable(false);pane.setSize(900,800);
                    long before=System.nanoTime();if(args.length>0)pane.setDocument(preparedDocument);else pane.setText(html);times[0]=(System.nanoTime()-before)/1e6;
                    try{if(!pane.getDocument().getText(0,pane.getDocument().getLength()).contains("End of preview benchmark."))throw new AssertionError("preview truncated");}
                    catch(javax.swing.text.BadLocationException error){throw new AssertionError(error);}
                    before=System.nanoTime();var preferred=pane.getPreferredSize();pane.setSize(900,Math.max(800,preferred.height));
                    var image=new BufferedImage(900,800,BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();
                    try{pane.paint(graphics);graphics.translate(0,-Math.max(0,preferred.height-800));pane.paint(graphics);}finally{graphics.dispose();}times[1]=(System.nanoTime()-before)/1e6;
                    pane.setDocument(pane.getEditorKit().createDefaultDocument());
                });
                System.out.printf(java.util.Locale.ROOT,"{\"kind\":\"%s\",\"chars\":%d,\"sample\":%d,\"render_ms\":%.3f,\"parse_ms\":%.3f,\"install_ms\":%.3f,\"layout_paint_ms\":%.3f}%n",kind,source.length(),sample,render,parse,times[0],times[1]);
            }
        }
    }
}
