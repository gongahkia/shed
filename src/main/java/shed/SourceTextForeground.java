package shed;

import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Font;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JTextArea;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import javax.swing.text.TabExpander;

/** Foreground runs painted by the source view, before any caret or decoration. EDT-owned. */
final class SourceTextForeground {
    private static final String PROPERTY = "shed.sourceForeground";
    private final Supplier<List<SyntaxSpan>> syntax, semantic;
    private static final int MAX_LAYOUTS = 128, MAX_CHARACTERS = 65536, MAX_RUN_LENGTH = 4096, MAX_COLORS = 256;
    private final Map<LayoutKey, LayoutRun> layouts = new LinkedHashMap<>(16, .75f, true);
    private int cachedCharacters;
    private record ColorRun(int start, int end, Color color) { }
    private record LayoutKey(String text, Font font, Color foreground, FontRenderContext context,
                             FontMetrics metrics, List<ColorRun> colors) { }
    private record LayoutRun(TextLayout layout, Color uniformColor, int advance) { }

    private SourceTextForeground(Supplier<List<SyntaxSpan>> syntax, Supplier<List<SyntaxSpan>> semantic) {
        this.syntax = syntax;
        this.semantic = semantic;
    }

    static void install(JTextArea area, Supplier<List<SyntaxSpan>> syntax, Supplier<List<SyntaxSpan>> semantic) {
        area.putClientProperty(PROPERTY, new SourceTextForeground(syntax, semantic));
    }

    static SourceTextForeground forArea(java.awt.Container container) {
        return container instanceof JTextArea area && area.isEnabled()
            && area.getClientProperty(PROPERTY) instanceof SourceTextForeground foreground ? foreground : null;
    }

    int draw(JTextArea area, Graphics graphics, int x, int y, int start, int end, TabExpander tabs)
        throws BadLocationException {
        List<SyntaxSpan> lexical = syntax.get(), meanings = semantic.get();
        Segment text = new Segment();
        area.getDocument().getText(start, end - start, text);
        var metrics = area.getFontMetrics(area.getFont());
        Graphics2D target = withComponentTextHints(area, (Graphics2D) graphics);
        Color originalColor = target.getColor();
        try {
            int run = text.offset, limit = run + text.count;
            for (int i = run; i <= limit; i++) {
                char character = i < limit ? text.array[i] : '\n';
                if (character != '\t' && character != '\n' && character != '\r') continue;
                if (i > run) {
                    int offset = start + run - text.offset;
                    String value = new String(text.array, run, i - run);
                    LayoutRun shaped = layout(area, target, value, metrics, lexical, meanings, offset, text.array, run);
                    if (shaped.uniformColor() != null) {
                        target.setColor(shaped.uniformColor());
                        target.drawString(value, (float) x, (float) y);
                    } else {
                        shaped.layout().draw(target, x, y);
                    }
                    x += shaped.advance();
                }
                if (character == '\t') x = (int) tabs.nextTabStop(x, start + i - text.offset);
                run = i + 1;
            }
            return x;
        } finally {
            if (target != graphics) target.dispose();
            else if (!originalColor.equals(target.getColor())) target.setColor(originalColor);
        }
    }

    private static Graphics2D withComponentTextHints(JTextArea area, Graphics2D graphics) {
        Object antialiasing = area.getClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING);
        if (antialiasing == null) return graphics;
        Object contrast = area.getClientProperty(RenderingHints.KEY_TEXT_LCD_CONTRAST);
        if (antialiasing.equals(graphics.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING))
            && (contrast == null || contrast.equals(graphics.getRenderingHint(RenderingHints.KEY_TEXT_LCD_CONTRAST)))) {
            return graphics;
        }
        // Swing's stock text paint gives the component hints priority over the incoming graphics.
        Graphics2D copy = (Graphics2D) graphics.create();
        copy.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, antialiasing);
        if (contrast != null) copy.setRenderingHint(RenderingHints.KEY_TEXT_LCD_CONTRAST, contrast);
        return copy;
    }

    private LayoutRun layout(JTextArea area, Graphics2D graphics, String value, FontMetrics metrics,
                             List<SyntaxSpan> lexical, List<SyntaxSpan> meanings, int offset, char[] characters, int from) {
        LayoutKey key = null;
        if (value.length() <= MAX_RUN_LENGTH) {
            List<ColorRun> colors = new ArrayList<>();
            collect(colors, lexical, offset, offset + value.length());
            collect(colors, meanings, offset, offset + value.length());
            if (colors.size() <= MAX_COLORS) {
                key = new LayoutKey(value, area.getFont(), area.getForeground(), graphics.getFontRenderContext(), metrics, List.copyOf(colors));
                LayoutRun cached = layouts.get(key);
                if (cached != null) return cached;
            }
        }
        AttributedString styled = new AttributedString(value);
        styled.addAttribute(TextAttribute.FONT, area.getFont());
        styled.addAttribute(TextAttribute.FOREGROUND, area.getForeground());
        apply(styled, lexical, offset, offset + value.length());
        apply(styled, meanings, offset, offset + value.length());
        var iterator = styled.getIterator();
        // Keep single-color runs on Swing's drawString path. Shape mixed-color runs together so
        // a syntax boundary does not move glyphs or break a cluster.
        Color uniformColor = iterator.getRunLimit(TextAttribute.FOREGROUND) == value.length()
            ? (Color) iterator.getAttribute(TextAttribute.FOREGROUND) : null;
        TextLayout layout = uniformColor == null ? new TextLayout(iterator, graphics.getFontRenderContext()) : null;
        LayoutRun result = new LayoutRun(layout, uniformColor, metrics.charsWidth(characters, from, value.length()));
        if (key != null) {
            layouts.put(key, result); cachedCharacters += value.length();
            var entries = layouts.entrySet().iterator();
            while (layouts.size() > MAX_LAYOUTS || cachedCharacters > MAX_CHARACTERS) {
                cachedCharacters -= entries.next().getKey().text().length(); entries.remove();
            }
        }
        return result;
    }

    private static void collect(List<ColorRun> colors, List<SyntaxSpan> spans, int start, int end) {
        for (int index = firstEndingAfter(spans, start); index < spans.size() && colors.size() <= MAX_COLORS; index++) {
            SyntaxSpan span = spans.get(index);
            if (span.start >= end) break;
            int from = Math.max(start, span.start), to = Math.min(end, span.end);
            if (to > from) colors.add(new ColorRun(from - start, to - start, span.color));
        }
    }

    private static void apply(AttributedString text, List<SyntaxSpan> spans, int start, int end) {
        for (int index = firstEndingAfter(spans, start); index < spans.size(); index++) {
            SyntaxSpan span = spans.get(index);
            if (span.start >= end) break;
            int from = Math.max(start, span.start), to = Math.min(end, span.end);
            if (to > from) text.addAttribute(TextAttribute.FOREGROUND, span.color, from - start, to - start);
        }
    }

    private static int firstEndingAfter(List<SyntaxSpan> spans, int position) {
        int low = 0, high = spans.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (spans.get(middle).end <= position) low = middle + 1;
            else high = middle;
        }
        return low;
    }
}
