package shed;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LspHoverDialogTest {
    @Test void displaysJdtSourceAttributionAsFileAndLine() {
        assertEquals("String shed.FormatterController.formatCurrent()\nSource: FormatterController.java:44",
            LspHoverDialog.displayContents("String shed.FormatterController.formatCurrent()\n"
                + "Source:\n*[shed](file:///home/test/project/FormatterController.java#44)\n*"));
    }

    @Test void preservesSurroundingDocumentationAndDecodesTheFileName() {
        assertEquals("Signature\nSource: Example File.java:15\n\nSee [guide](https://example.test/guide).",
            LspHoverDialog.displayContents("Signature\nSource: *[workspace](file:///path/Example%20File.java#15)*"
                + "\n\nSee [guide](https://example.test/guide)."));
    }

    @Test void leavesOtherServerTextAlone() {
        String text = "Signature\nSource: [documentation](https://example.test/api)\nMore details.";
        assertEquals(text, LspHoverDialog.displayContents(text));
    }
}
