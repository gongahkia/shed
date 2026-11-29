package shed;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;

/** Bundled MathJax, using SVG path fonts without a browser, Node, or runtime downloads. */
final class MathJaxRenderer {
    private static Context context;
    private static Value renderer;
    private MathJaxRenderer() { }

    // callers serialize this shared Graal context with MarkdownPreviewAssets.MATH_LOCK
    static synchronized String render(String formula, boolean display, float size, Color foreground, int maxWidth, int maxHeight) throws IOException {
        if (!Float.isFinite(size) || size <= 0 || size > 256) throw new IOException("invalid math size");
        try {
            initialize();
            String svg = renderer.execute(formula, display, size,
                String.format(Locale.ROOT, "#%06x", foreground.getRGB() & 0xffffff)).asString();
            if (svg.length() > 2 * 1024 * 1024) throw new IOException("math SVG exceeds 2 MiB");
            // dimensions are emitted by our trusted wrapper before Batik allocates an image
            var bounds = java.util.regex.Pattern.compile("width=\"([0-9]+)\" height=\"([0-9]+)\"").matcher(svg);
            if (!bounds.find() || Long.parseLong(bounds.group(1)) > maxWidth || Long.parseLong(bounds.group(2)) > maxHeight)
                throw new IOException("math result is too large");
            return svg;
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("MathJax: " + error.getMessage(), error);
        }
    }

    private static void initialize() throws IOException {
        if (renderer != null) return;
        try (var resource = MathJaxRenderer.class.getResourceAsStream("/assets/mathjax/mathjax-svg.js")) {
            if (resource == null) throw new IOException("bundled MathJax engine is missing");
            Context created = Context.newBuilder("js").allowAllAccess(false)
                .option("engine.WarnInterpreterOnly", "false").option("js.ecmascript-version", "2022").build();
            try {
                created.eval(Source.newBuilder("js", new String(resource.readAllBytes(), StandardCharsets.UTF_8), "shed-mathjax.js").build());
                Value function = created.getBindings("js").getMember("ShedMathJax").getMember("render");
                context = created;
                renderer = function;
            } catch (IOException | RuntimeException error) {
                created.close();
                throw error;
            }
        }
    }
}
