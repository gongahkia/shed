package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class MathJaxRendererTest {
    @Test void actualEngineRendersPackagesWithOfflinePathFonts() throws Exception {
        for (String tex : List.of("x^2", "\\frac{1}{2}", "\\begin{bmatrix}a&b\\\\c&d\\end{bmatrix}",
                "\\begin{aligned}a&=b+c\\\\d&=e\\end{aligned}", "\\ce{H2O}", "\\cancel{x}",
                "\\newcommand{\\foo}{x}\\foo", "\\bra{x}\\ket{y}")) {
            String svg = MathJaxRenderer.render(tex, true, 20, Color.BLACK, 4096, 4096);
            assertTrue(svg.contains("<path"), tex);
            assertFalse(svg.contains("<script"));
            assertFalse(svg.contains("href="), "font glyphs must be inline paths");
            var image = MarkdownPreviewAssets.renderMathImage(tex, true, Color.BLACK, 20, 4096, 4096);
            assertTrue(image.getWidth() > 2 && image.getHeight() > 2);
        }
    }
    @Test void failuresAreBoundedAndDoNotLeakMacros() throws Exception {
        MathJaxRenderer.render("\\newcommand{\\foo}{x}\\foo", true, 20, Color.BLACK, 4096, 4096);
        for (String tex : List.of("\\foo", "\\frac{", "\\require{html}", "\\href{file:///etc/passwd}{x}",
                "\\def\\x{\\x}\\x"))
            assertThrows(IllegalArgumentException.class, () -> MathJaxRenderer.render(tex, true, 20, Color.BLACK, 4096, 4096), tex);
        assertThrows(IOException.class, () -> MarkdownPreviewAssets.renderMathImage("x".repeat(65537),true,Color.BLACK,20,4096,4096));
        assertThrows(IOException.class, () -> MathJaxRenderer.render("x^2", true, 20, Color.BLACK, 1, 1));
        assertNotNull(MarkdownPreviewAssets.renderMathImage("x^2", false, Color.WHITE, 16, 4096, 4096));
    }
}
