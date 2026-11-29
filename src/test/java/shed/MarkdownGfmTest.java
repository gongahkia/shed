package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.Font;
import org.junit.jupiter.api.Test;

class MarkdownGfmTest {
    private String basic(String input){return MarkdownPreviewRenderer.renderBasic(input,"GFM",new Font(Font.DIALOG,0,13),Color.WHITE,Color.BLACK,null);}
    @Test void coreGfmExtensionsAndGithubExtrasProduceSafeSemanticMarkup()throws Exception{
        String html=basic("""
            # Example

            | Name | Value |
            | :--- | ---: |
            | a\\|b | `x` |

            - [x] done
              - [ ] nested

            ~~old~~ **strong** *emphasis*

            www.example.com and reader@example.com and https://example.com/a?q=1.

            > [!WARNING]
            > Careful

            A note[^one].

            [^one]: Footnote body.
            """);
        for(String expected:new String[]{"<table>","a|b","<code>x</code>","type=\"checkbox\"","checked=\"\"","disabled=\"\"",
                "<del>old</del>","<strong>strong</strong>","<em>emphasis</em>","markdown-alert-warning","Footnote body."})assertTrue(html.contains(expected),expected+"\n"+html);
        var hrefs=new java.util.HashSet<String>();
        new javax.swing.text.html.parser.ParserDelegator().parse(new java.io.StringReader(html),new javax.swing.text.html.HTMLEditorKit.ParserCallback(){
            @Override public void handleStartTag(javax.swing.text.html.HTML.Tag tag,javax.swing.text.MutableAttributeSet attributes,int position){
                if(tag==javax.swing.text.html.HTML.Tag.A)hrefs.add(String.valueOf(attributes.getAttribute(javax.swing.text.html.HTML.Attribute.HREF)));
            }
        },true);
        assertTrue(hrefs.containsAll(java.util.Set.of("http://www.example.com","mailto:reader@example.com","https://example.com/a?q=1")),hrefs.toString());
        assertFalse(hrefs.contains("https://example.com/a?q=1."),"trailing punctuation is outside autolink");
    }
    @Test void mathDoesNotRewriteCodeExamplesEscapedDelimitersOrCurrency()throws Exception{
        String input="""
            `` `$x$` `` and `\\(x\\)`

                $indented$

            ````text
            ```mermaid
            flowchart LR
            A-->B
            ```
            $fenced$
            ````

            \\$5.00 and $10.00, then $5 to $10. Also $x^2$.
            """;
        try(var assets=new MarkdownPreviewAssets()){
            String html=MarkdownPreviewRenderer.render(input,"Math",new Font(Font.DIALOG,0,13),Color.WHITE,Color.BLACK,assets,null);
            assertEquals(1,html.split("alt=\"math\"",-1).length-1,html);
            assertTrue(html.contains("$indented$"));assertTrue(html.contains("$fenced$"));assertFalse(html.contains("alt=\"Mermaid diagram\""));
            assertTrue(html.contains("$5 to $10"));
        }
    }
    @Test void allPreviewMathDelimitersAndGithubMathFenceUseMathJax()throws Exception{
        String input="$x^2$ and \\(x^2\\)\n\n$$x^2$$\n\n\\[x^2\\]\n\n```math\nx^2\n```\n";
        try(var assets=new MarkdownPreviewAssets()){
            String html=MarkdownPreviewRenderer.render(input,"Math",new Font(Font.DIALOG,0,13),Color.WHITE,Color.BLACK,assets,null);
            assertEquals(5,html.split("alt=\"math\"",-1).length-1,html);
        }
    }
    @Test void unsafeRawHtmlAndJavascriptRemainUnavailable(){
        String html=basic("<script>alert(1)</script>\n\n<iframe src=\"https://example.com\"></iframe>\n\n<a href=\"javascript:alert(1)\">unsafe</a>\n\n<img src=\"ftp://example.com/a.png\" onerror=\"alert(1)\">\n");
        assertFalse(html.contains("<script"));assertFalse(html.contains("<iframe"));assertFalse(html.contains("href=\"javascript:"));assertFalse(html.contains("onerror="));assertFalse(html.contains("src=\"ftp://example.com/a.png\""));
    }
}
