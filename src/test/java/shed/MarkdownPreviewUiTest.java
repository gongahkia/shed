package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import javax.swing.*;
import javax.swing.text.*;
import org.junit.jupiter.api.Test;

class MarkdownPreviewUiTest {
    static JEditorPane pane(String markdown,int width,Color bg,Color fg)throws Exception{
        var kit=new MarkdownPreviewHtmlKit();var document=kit.createDefaultDocument();
        kit.read(new StringReader(MarkdownPreviewRenderer.renderBasic(markdown,"test",new Font(Font.DIALOG,0,16),bg,fg,null)),document,0);
        var pane=new JEditorPane();pane.setEditorKit(kit);pane.setDocument(document);pane.setSize(width,2000);
        var image=new BufferedImage(width,2000,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();try{pane.paint(g);}finally{g.dispose();}return pane;
    }
    static GlyphView glyph(View view,int offset){
        if(view instanceof GlyphView glyph&&view.getStartOffset()<=offset&&view.getEndOffset()>offset)return glyph;
        for(int i=0;i<view.getViewCount();i++){var found=glyph(view.getView(i),offset);if(found!=null)return found;}return null;
    }
    static GlyphView word(JEditorPane pane,String word)throws Exception{
        int offset=pane.getDocument().getText(0,pane.getDocument().getLength()).indexOf(word);
        assertTrue(offset>=0,word);var result=glyph(pane.getUI().getRootView(pane),offset);
        if(result==null)for(var child:children(pane))if(child instanceof JEditorPane nested&&nested!=pane&&nested.getDocument().getText(0,nested.getDocument().getLength()).contains(word))return word(nested,word);
        assertNotNull(result,word);return result;
    }
    static java.util.List<Component> children(Container root){var found=new java.util.ArrayList<Component>();for(Component child:root.getComponents()){found.add(child);if(child instanceof Container container)found.addAll(children(container));}return found;}
    static double luminance(Color c){double value=0;double[] weights={.2126,.7152,.0722};int[] channels={c.getRed(),c.getGreen(),c.getBlue()};for(int i=0;i<3;i++){double v=channels[i]/255.;value+=weights[i]*(v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4));}return value;}
    @Test void codeIsReadableAndHeadingCodeRetainsHeadingSizeInBothThemes()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            for(boolean dark:new boolean[]{false,true}){
                Color bg=dark?new Color(0x20242b):Color.WHITE,fg=dark?new Color(0xeeeeee):new Color(0x303642);
                var pane=pane("# Heading `symbol`\n\nBody `inline`\n\n```\nblock\n```\n",800,bg,fg);
                GlyphView heading=word(pane,"Heading"),symbol=word(pane,"symbol"),inline=word(pane,"inline"),block=word(pane,"block");
                assertEquals(heading.getFont().getSize(),symbol.getFont().getSize());
                var styles=((javax.swing.text.html.HTMLDocument)block.getDocument()).getStyleSheet();
                assertEquals(styles.getBackground(styles.getRule("pre")),block.getBackground(),"nested code must match the fenced panel background");
                assertNotEquals(bg,inline.getBackground(),"inline code needs a visible pill background");
                for(var glyph:new GlyphView[]{inline,block}){
                    assertNotNull(glyph.getBackground());double a=luminance(glyph.getForeground()),b=luminance(glyph.getBackground());
                    assertTrue((Math.max(a,b)+.05)/(Math.min(a,b)+.05)>=4.5,"code contrast");
                }
            }
        }catch(Exception error){throw new AssertionError(error);}});
    }
    @Test void numberedListsAndSafeVideoLinksSurviveTheCompleteHtmlPipeline()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=pane("3. Third step\n\n<video src=\"https://example.com/movie.mp4\" controls></video>\n\n<video src=\"javascript:alert(1)\"></video>\n\n`<video src=\"example.mp4\"></video>`",600,Color.WHITE,Color.BLACK);
            var document=(javax.swing.text.html.HTMLDocument)pane.getDocument();
            boolean start=false;var elements=new ElementIterator(document);
            for(Element e=elements.first();e!=null;e=elements.next())if("3".equals(String.valueOf(e.getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.START))))start=true;
            assertTrue(start,"ordered list start must reach Swing");
            var links=document.getIterator(javax.swing.text.html.HTML.Tag.A);assertTrue(links.isValid());
            assertEquals("https://example.com/movie.mp4",links.getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.HREF));
            links.next();assertFalse(links.isValid(),"unsafe video URL must not become a link");
            String text=document.getText(0,document.getLength());assertTrue(text.contains("Video unavailable"));assertTrue(text.contains("<video src=\"example.mp4\"></video>"),"code samples remain literal");
            try(var assets=new MarkdownPreviewAssets(()->false,()->{})){
                String html=MarkdownPreviewRenderer.render("![](https://example.com/badge.png)","test",null,null,null,assets,null);
                assertTrue(html.contains("remote images disabled: example.com"));
                assertFalse(assets.resolveRemoteImage("https://example.com/badge.png").isPending());
            }
        }catch(Exception error){throw new AssertionError(error);}});
    }
    @Test void alertsHaveAVisibleBoundaryAndListsHaveReadableSpacing()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=pane("> [!IMPORTANT]\n> Read this first.\n\n- Item alpha\n- Item beta\n",700,Color.WHITE,Color.BLACK);
            var label=word(pane,"Important");assertTrue(label.getFont().isBold());
            boolean border=false;
            for(View view=label;view!=null;view=view.getParent()){
                Object width=view.getAttributes()==null?null:view.getAttributes().getAttribute(javax.swing.text.html.CSS.Attribute.BORDER_LEFT_WIDTH);
                if(width!=null&&width.toString().equals("4px"))border=true;
            }
            assertTrue(border,"callouts must retain their visible border in Swing");
            String text=pane.getDocument().getText(0,pane.getDocument().getLength());
            var first=pane.modelToView2D(text.indexOf("Item alpha"));var second=pane.modelToView2D(text.indexOf("Item beta"));
            assertTrue(second.getY()-first.getY()>=pane.getFontMetrics(word(pane,"Item alpha").getFont()).getHeight()+3,"list entries need breathing room");
        }catch(Exception error){throw new AssertionError(error);}});
    }
}
