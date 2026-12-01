package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.DefaultHighlighter;
import org.junit.jupiter.api.Test;

/** Real source UI/view paints, without a desktop window or native process. */
class SourceTextForegroundTest {
    private static final Color BLUE = new Color(0x315FBA), RED = new Color(0xC45555);

    private static JTextArea area(String text, boolean wrap, boolean words, boolean source) {
        JTextArea area = new JTextArea(text) {
            @Override protected void paintComponent(Graphics graphics) {
                EditorUiController.applyEditorTextRenderingHints((Graphics2D) graphics);
                super.paintComponent(graphics);
            }
        };
        area.putClientProperty(SourcePlainView.SOURCE_PROPERTY, source);
        area.setUI(new WorkbenchStyle.TextAreaUI());
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 19));
        area.setForeground(BLUE);area.setBackground(Color.WHITE);area.setTabSize(4);
        area.setSelectedTextColor(Color.WHITE);area.setSelectionColor(new Color(0x547368));
        area.setLineWrap(wrap);area.setWrapStyleWord(words);area.setSize(230,200);
        area.getCaret().setVisible(false);
        return area;
    }

    private static BufferedImage paint(JTextArea area, int scale) {
        BufferedImage image = new BufferedImage(area.getWidth()*scale,area.getHeight()*scale,BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { graphics.scale(scale,scale);area.paint(graphics); } finally { graphics.dispose(); }
        return image;
    }

    private static void samePixels(BufferedImage expected, BufferedImage actual) {
        assertArrayEquals(expected.getRGB(0,0,expected.getWidth(),expected.getHeight(),null,0,expected.getWidth()),
            actual.getRGB(0,0,actual.getWidth(),actual.getHeight(),null,0,actual.getWidth()),
            "source glyphs must match a single stock text paint");
    }

    @Test void overlappingLexicalAndSemanticTokensPaintEachGlyphOnce() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text="import FutureTask;\nvalue = 42;";
            JTextArea expected=area(text,false,false,false),actual=area(text,false,false,true);
            actual.setForeground(Color.BLACK);
            SourceTextForeground.install(actual,()->List.of(new SyntaxSpan(0,text.length(),RED)),
                ()->List.of(new SyntaxSpan(0,text.length(),BLUE)));
            assertTrue(SourcePlainView.paintsForeground(actual));
            for(int scale:new int[]{1,2})samePixels(paint(expected,scale),paint(actual,scale));
        });
    }

    @Test void coloredRunsRetainTabsWrappingSelectionHighlightsAndDocumentGeometry() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                String text="alpha\tcafé value = 42;\nmore repeated words here";
                for(boolean wrap:new boolean[]{false,true})for(boolean words:new boolean[]{false,true}){
                    JTextArea expected=area(text,wrap,words,false),actual=area(text,wrap,words,true);
                    var events=new AtomicInteger();actual.getDocument().addDocumentListener(new DocumentListener(){
                        public void insertUpdate(DocumentEvent event){events.incrementAndGet();}
                        public void removeUpdate(DocumentEvent event){events.incrementAndGet();}
                        public void changedUpdate(DocumentEvent event){events.incrementAndGet();}
                    });
                    SourceTextForeground.install(actual,()->List.of(new SyntaxSpan(0,5,BLUE),new SyntaxSpan(6,10,BLUE),
                        new SyntaxSpan(11,16,BLUE),new SyntaxSpan(19,21,BLUE)),List::of);
                    assertTrue(SourcePlainView.paintsForeground(actual));
                    for(JTextArea area:new JTextArea[]{expected,actual}){
                        area.getHighlighter().addHighlight(11,16,new DefaultHighlighter.DefaultHighlightPainter(new Color(0xFFE5A5)));
                        area.select(18,21);area.getCaret().setSelectionVisible(true);
                    }
                    for(int scale:new int[]{1,2}){
                        try{samePixels(paint(expected,scale),paint(actual,scale));}
                        catch(AssertionError error){throw new AssertionError("wrap="+wrap+", words="+words+", scale="+scale,error);}
                    }
                    assertEquals(expected.getPreferredSize(),actual.getPreferredSize());
                    for(int i=0;i<=text.length();i++)assertEquals(expected.modelToView2D(i),actual.modelToView2D(i));
                    assertEquals(text,actual.getText());assertEquals(0,events.get());
                }
            } catch(Exception error){throw new AssertionError(error);}
        });
    }

    @Test void completionDismissalRestoresTheColoredSourceView() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                String text="FutureTask value;";
                for(boolean wrap:new boolean[]{false,true}){
                    JTextArea expected=area(text,wrap,true,false),actual=area(text,wrap,true,true);
                    SourceTextForeground.install(actual,()->List.of(new SyntaxSpan(0,text.length(),BLUE)),List::of);
                    var completion=new InlineCompletionDisplay(actual);completion.show(11,"suggested ");completion.clear();
                    assertTrue(SourcePlainView.paintsForeground(actual));
                    samePixels(paint(expected,1),paint(actual,1));assertEquals(text,actual.getText());
                }
            } catch(Exception error){throw new AssertionError(error);}
        });
    }

    @Test void sourcePaintUsesTheSwingComponentsTextAntialiasingHint() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = "import FutureTask;\tcafé";
            JTextArea expected = area(text, false, false, false);
            JTextArea actual = area(text, false, false, true);
            SourceTextForeground.install(actual, () -> List.of(new SyntaxSpan(0, text.length(), BLUE)), List::of);
            for (JTextArea area : List.of(expected, actual)) {
                area.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            }
            for (int scale : new int[]{1, 2}) samePixels(paint(expected, scale), paint(actual, scale));
        });
    }

    private static BufferedImage scaledPaint(JTextArea area, double scale) {
        BufferedImage image = new BufferedImage((int)Math.ceil(area.getWidth()*scale),
            (int)Math.ceil(area.getHeight()*scale),BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics=image.createGraphics();
        try { graphics.scale(scale,scale); area.paint(graphics); } finally { graphics.dispose(); }
        return image;
    }

    @Test void cachedUnicodeLayoutsMatchFreshRenderingAfterStyleFontTextAndScaleChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var lexical=new java.util.concurrent.atomic.AtomicReference<List<SyntaxSpan>>(List.of());
            var semantic=new java.util.concurrent.atomic.AtomicReference<List<SyntaxSpan>>(List.of());
            JTextArea cached=area("",false,false,true),fresh=area("",false,false,true);
            SourceTextForeground.install(cached,lexical::get,semantic::get);
            String[] texts={"alpha\tcafé é 😀", "العربية אבג 👩‍💻 क्ष", "中文 日本語 한글", "office ffi → value"};
            for(int iteration=0;iteration<12;iteration++){
                String text=texts[iteration%texts.length];
                lexical.set(List.of(new SyntaxSpan(0,text.length(),iteration%2==0?RED:BLUE)));
                semantic.set(List.of(new SyntaxSpan(0,Math.min(4,text.length()),iteration%3==0?Color.MAGENTA:BLUE)));
                for(JTextArea area:new JTextArea[]{cached,fresh}){
                    area.setText(text);area.setFont(new Font(iteration%2==0?Font.MONOSPACED:Font.DIALOG,
                        iteration%3==0?Font.BOLD:Font.PLAIN,17+iteration%3));
                    area.setForeground(iteration%2==0?Color.BLACK:Color.DARK_GRAY);area.setTabSize(2+iteration%5);
                    area.select(2,5);area.getCaret().setSelectionVisible(true);
                }
                for(double scale:new double[]{1,1.25,1.5,2}){
                    SourceTextForeground.install(fresh,lexical::get,semantic::get);
                    BufferedImage expected=scaledPaint(fresh,scale);
                    samePixels(expected,scaledPaint(cached,scale));samePixels(expected,scaledPaint(cached,scale));
                }
            }
        });
    }

    @Test void layoutReuseIsBoundedAndLongRunsAreNotRetained() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea area=area("same text",false,false,true);
                SourceTextForeground.install(area,List::of,List::of);
                var foreground=SourceTextForeground.forArea(area);
                var field=SourceTextForeground.class.getDeclaredField("layouts");field.setAccessible(true);
                var characters=SourceTextForeground.class.getDeclaredField("cachedCharacters");characters.setAccessible(true);
                paint(area,1);var cache=(java.util.Map<?,?>)field.get(foreground);
                assertFalse(cache.isEmpty());Object first=cache.values().iterator().next();
                paint(area,1);assertSame(first,cache.values().iterator().next());
                for(int i=0;i<150;i++){area.setText("line"+i+" ".repeat(1000));paint(area,1);}
                assertTrue(cache.size()<=128);assertTrue(characters.getInt(foreground)<=65536);
                int count=cache.size();area.setText("long".repeat(3000));paint(area,1);assertEquals(count,cache.size());
            } catch(Exception error){throw new AssertionError(error);}
        });
    }
}
