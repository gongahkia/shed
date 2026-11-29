package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import javax.swing.SwingUtilities;
import javax.swing.text.View;
import javax.swing.text.html.CSS;
import org.junit.jupiter.api.Test;

class MarkdownGithubStyleTest {
    @Test void headingCodeUsesHeadingTypefaceAndRulesWhileBodyCodeStaysCompact()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=MarkdownPreviewUiTest.pane("# `Shed` - a SHit EDitor\n\nOrdinary text with `inline`.\n\n## Stack\n\n```console\n$ make run .\n```",900,Color.WHITE,new Color(0x1f2328));
            var title=MarkdownPreviewUiTest.word(pane,"Shed");var body=MarkdownPreviewUiTest.word(pane,"Ordinary");var code=MarkdownPreviewUiTest.word(pane,"inline");
            assertEquals(body.getFont().getFamily(),title.getFont().getFamily());assertTrue(title.getFont().getSize()>=body.getFont().getSize()*1.8);
            assertNotNull(title.getBackground());assertNotEquals(Color.WHITE,title.getBackground());assertTrue(code.getFont().getSize()<body.getFont().getSize());
            boolean rule=false;for(View parent=title;parent!=null;parent=parent.getParent())if(parent.getAttributes()!=null&&"1px".equals(String.valueOf(parent.getAttributes().getAttribute(CSS.Attribute.BORDER_BOTTOM_WIDTH))))rule=true;
            assertTrue(rule,"major headings need the reference's visible divider");
        }catch(Exception error){throw new AssertionError(error);}});
    }
    @Test void listsAlignNearTheBodyAndDoNotKeepTheDefaultSwingIndent()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=MarkdownPreviewUiTest.pane("Body paragraph.\n\n- Item alpha\n- Item beta\n\n1. Numbered entry\n",900,Color.WHITE,Color.BLACK);
            String text=pane.getDocument().getText(0,pane.getDocument().getLength());
            double body=pane.modelToView2D(text.indexOf("Body paragraph")).getX();
            for(String label:new String[]{"Item alpha","Numbered entry"}){
                double indent=pane.modelToView2D(text.indexOf(label)).getX()-body;
                assertTrue(indent>=24&&indent<=36,"list indentation should match the reference: "+indent);
            }
        }catch(Exception error){throw new AssertionError(error);}});
    }
    @Test void inlineCodeDoesNotForceAnEarlyParagraphBreak()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=MarkdownPreviewUiTest.pane("If you'd prefer, `Shed` also features native installers for the below major platforms. These do not require a separate JDK or JRE.",900,Color.WHITE,Color.BLACK);
            String text=pane.getDocument().getText(0,pane.getDocument().getLength());
            assertEquals(pane.modelToView2D(text.indexOf("If you")).getY(),pane.modelToView2D(text.indexOf("Shed")).getY(),1,"normal word breaks must take priority over the long-token fallback");
        }catch(Exception error){throw new AssertionError(error);}});
    }
    @Test void importantLabelUsesItsPurpleAccentAndVideoRetainsAnExplicitLink()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var pane=MarkdownPreviewUiTest.pane("> [!IMPORTANT]\n> Use Java 21.\n\n<video src=\"https://example.com/demo.mov\" controls></video>",900,Color.WHITE,new Color(0x1f2328));
            assertEquals(new Color(0x7952b3),MarkdownPreviewUiTest.word(pane,"Important").getForeground());
            assertTrue(pane.getDocument().getText(0,pane.getDocument().getLength()).contains("opens outside the preview"));
            var links=((javax.swing.text.html.HTMLDocument)pane.getDocument()).getIterator(javax.swing.text.html.HTML.Tag.A);assertTrue(links.isValid());assertEquals("https://example.com/demo.mov",links.getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.HREF));
        }catch(Exception error){throw new AssertionError(error);}});
    }
}
