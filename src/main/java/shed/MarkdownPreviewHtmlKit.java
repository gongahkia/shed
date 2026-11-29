package shed;

import java.net.URL;
import java.util.Arrays;
import javax.swing.text.Document;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;

/** Keeps HTMLReader's per-line ElementSpecs from copying an entire PRE text buffer. */
final class MarkdownPreviewHtmlKit extends HTMLEditorKit {
    static final String FOCUS_HANDLER="shed.markdown.focusHandler",KEY_HANDLER="shed.markdown.keyHandler";
    private static final String BLOCK_CSS="shed.markdown.blockCss";
    private static final String PREPARED_BLOCKS="shed.markdown.preparedBlocks";
    private final boolean nested;
    private MarkdownVideoRegistry videos;
    MarkdownPreviewHtmlKit() { this(false); }
    MarkdownPreviewHtmlKit(MarkdownVideoRegistry videos){this(false);this.videos=videos;}
    private MarkdownPreviewHtmlKit(boolean nested) { this.nested=nested; }

    @Override public javax.swing.text.ViewFactory getViewFactory() {
        var stock=super.getViewFactory();
        return element->{
            Object tag=element.getAttributes().getAttribute(javax.swing.text.StyleConstants.NameAttribute);
            if(!nested&&videos!=null&&tag==javax.swing.text.html.HTML.Tag.DIV&&MarkdownVideoRegistry.isVideo(element))return new MarkdownVideoView(element,videos);
            if(tag==javax.swing.text.html.HTML.Tag.IMG){
                if(!nested&&"Mermaid diagram".equals(element.getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.ALT)))return new MarkdownDiagramView(element);
                return new ResponsiveImage(element);
            }
            if(!nested&&(tag==javax.swing.text.html.HTML.Tag.PRE||tag==javax.swing.text.html.HTML.Tag.TABLE))return new ScrollBlock(element);
            if(tag==javax.swing.text.html.HTML.Tag.CONTENT&&!nested)return new javax.swing.text.html.InlineView(element){
                @Override public float getMinimumSpan(int axis){return axis==X_AXIS?0:super.getMinimumSpan(axis);}
                @Override public int getBreakWeight(int axis,float position,float length){
                    int natural=super.getBreakWeight(axis,position,length);
                    return axis==X_AXIS&&natural==BadBreakWeight&&getPreferredSpan(axis)>length?GoodBreakWeight:natural;
                }
            };
            return stock.create(element);
        };
    }

    private static int contentWidth(javax.swing.text.View view) {
        var container=view.getContainer();
        int width=container==null?640:container.getWidth();
        return Math.max(1,width-52);
    }

    private static final class ResponsiveImage extends javax.swing.text.html.ImageView {
        private int lastWidth=-1,lastHeight=-1;
        private boolean reflowQueued;
        ResponsiveImage(javax.swing.text.Element element){super(element);}
        private java.awt.Dimension measured(int width,int height){
            boolean changed=lastWidth>0&&(lastWidth!=width||lastHeight!=height);lastWidth=width;lastHeight=height;
            if(changed&&!reflowQueued){
                reflowQueued=true;
                javax.swing.SwingUtilities.invokeLater(()->{
                    reflowQueued=false;if(getParent()==null)return;
                    preferenceChanged(null,true,true);
                    if(getContainer() instanceof javax.swing.JComponent component){component.revalidate();component.repaint();}
                });
            }
            return new java.awt.Dimension(width,height);
        }
        private java.awt.Dimension dimensions(){
            var image=getImage();int w=image==null?-1:image.getWidth(null),h=image==null?-1:image.getHeight(null);
            if(w<=0||h<=0)return measured(16,16);
            int available=contentWidth(this);double scale=1;
            Object width=getElement().getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.WIDTH);
            Object height=getElement().getAttributes().getAttribute(javax.swing.text.html.HTML.Attribute.HEIGHT);
            try{
                if(width!=null){String value=width.toString();double desired=value.endsWith("%")?available*Double.parseDouble(value.substring(0,value.length()-1))/100:Double.parseDouble(value);scale=desired/w;}
                else if(height!=null&&!height.toString().endsWith("%"))scale=Double.parseDouble(height.toString())/h;
            }catch(NumberFormatException ignored){ }
            scale=Math.min(scale,(double)available/w);
            return measured(Math.max(1,(int)Math.round(w*scale)),Math.max(1,(int)Math.round(h*scale)));
        }
        @Override public float getPreferredSpan(int axis){var size=dimensions();return axis==X_AXIS?size.width:size.height;}
        @Override public float getMinimumSpan(int axis){return axis==X_AXIS?0:getPreferredSpan(axis);}
        @Override public float getMaximumSpan(int axis){return getPreferredSpan(axis);}
        @Override public int getBreakWeight(int axis,float position,float length){return axis==X_AXIS?GoodBreakWeight:super.getBreakWeight(axis,position,length);}
        @Override public void paint(java.awt.Graphics graphics,java.awt.Shape allocation){
            var image=getImage();if(image==null||image.getWidth(null)<1){super.paint(graphics,allocation);return;}
            var bounds=allocation.getBounds();var size=dimensions();var g=(java.awt.Graphics2D)graphics.create();
            try{
                g.clip(bounds);g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                double scale=Math.min(1,Math.min(bounds.width/(double)size.width,bounds.height/(double)size.height));
                g.drawImage(image,bounds.x,bounds.y,Math.max(1,(int)Math.round(size.width*scale)),Math.max(1,(int)Math.round(size.height*scale)),null);
            }finally{g.dispose();}
        }
    }

    /** Wide blocks own their horizontal scroll; the document keeps the viewport's width. */
    private static final class ScrollBlock extends javax.swing.text.ComponentView {
        private javax.swing.JEditorPane content;
        private javax.swing.JScrollPane scroll;
        private int reportedHeight=-1;
        ScrollBlock(javax.swing.text.Element element){super(element);}
        @Override protected java.awt.Component createComponent(){
            content=new javax.swing.JEditorPane();var kit=new MarkdownPreviewHtmlKit(true);content.setEditorKit(kit);content.setEditable(false);
            content.putClientProperty(javax.swing.JEditorPane.HONOR_DISPLAY_PROPERTIES,Boolean.TRUE);
            var owner=getContainer();if(owner!=null){content.setFont(owner.getFont());content.setBackground(owner.getBackground());content.setForeground(owner.getForeground());}
            reloadContent();
            content.addHyperlinkListener(event->{if(getContainer() instanceof javax.swing.JEditorPane editor)editor.fireHyperlinkUpdate(event);});
            if(owner instanceof javax.swing.JComponent component){
                if(component.getClientProperty(KEY_HANDLER) instanceof java.awt.event.KeyListener listener)content.addKeyListener(listener);
                if(component.getClientProperty(FOCUS_HANDLER) instanceof Runnable activate){
                    content.addFocusListener(new java.awt.event.FocusAdapter(){@Override public void focusGained(java.awt.event.FocusEvent event){activate.run();}});
                    content.addMouseListener(new java.awt.event.MouseAdapter(){@Override public void mousePressed(java.awt.event.MouseEvent event){activate.run();}});
                }
            }
            boolean table=getElement().getAttributes().getAttribute(javax.swing.text.StyleConstants.NameAttribute)==javax.swing.text.html.HTML.Tag.TABLE;
            content.getAccessibleContext().setAccessibleName(table?"Markdown table":"Markdown code block");
            scroll=new javax.swing.JScrollPane(content,javax.swing.JScrollPane.VERTICAL_SCROLLBAR_NEVER,javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            scroll.setBorder(javax.swing.BorderFactory.createEmptyBorder());
            if(table)return scroll;
            var copy=new javax.swing.JButton(WorkbenchIcons.COPY);copy.setToolTipText("Copy code");copy.setBorderPainted(false);copy.setContentAreaFilled(false);copy.getAccessibleContext().setAccessibleName("Copy code");copy.setMargin(new java.awt.Insets(2,3,2,3));
            copy.addActionListener(event->{
                try{
                    String code=getDocument().getText(getStartOffset(),Math.min(getDocument().getLength(),getEndOffset())-getStartOffset());
                    java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(code),null);
                    copy.setToolTipText("Copied");
                }catch(javax.swing.text.BadLocationException|IllegalStateException|java.awt.HeadlessException error){copy.setToolTipText("Unable to copy: "+error.getMessage());}
            });
            var panel=new javax.swing.JPanel(null){
                @Override public void doLayout(){scroll.setBounds(0,0,getWidth(),getHeight());var size=copy.getPreferredSize();copy.setBounds(Math.max(0,getWidth()-size.width-8),6,size.width,size.height);}
            };
            panel.add(scroll);panel.add(copy);panel.setComponentZOrder(copy,0);return panel;
        }
        private void reloadContent(){
            var document=(HTMLDocument)getDocument();
            try{
                Object prepared=document.getProperty(PREPARED_BLOCKS);
                var child=prepared instanceof java.util.Map<?,?> blocks&&blocks.get(getStartOffset()) instanceof HTMLDocument found
                    ?found:blockDocument(document,getElement());
                content.setDocument(child);
            }catch(java.io.IOException|javax.swing.text.BadLocationException error){content.setText("Unable to display block: "+error.getMessage());}
        }

        private boolean refreshQueued;
        private void refreshContent(){
            if(refreshQueued)return;refreshQueued=true;
            javax.swing.SwingUtilities.invokeLater(()->{
                refreshQueued=false;if(getParent()==null||content==null)return;
                reloadContent();preferenceChanged(null,true,true);
            });
        }
        @Override public void insertUpdate(javax.swing.event.DocumentEvent event,java.awt.Shape allocation,javax.swing.text.ViewFactory factory){refreshContent();}
        @Override public void removeUpdate(javax.swing.event.DocumentEvent event,java.awt.Shape allocation,javax.swing.text.ViewFactory factory){refreshContent();}
        @Override public void changedUpdate(javax.swing.event.DocumentEvent event,java.awt.Shape allocation,javax.swing.text.ViewFactory factory){refreshContent();}
        @Override public float getMinimumSpan(int axis){return axis==X_AXIS?32:getPreferredSpan(axis);}
        @Override public float getPreferredSpan(int axis){
            int width=contentWidth(this);if(axis==X_AXIS)return width;
            if(content==null)return 32;
            var preferred=content.getPreferredSize();content.setSize(Math.max(width,preferred.width),100000);
            int height=content.getPreferredSize().height+(preferred.width>width?scroll.getHorizontalScrollBar().getPreferredSize().height:0)+4;
            if(height!=reportedHeight){
                reportedHeight=height;
                // the embedded HTML view may acquire its real height after the outer flow cached it
                javax.swing.SwingUtilities.invokeLater(()->{if(getParent()!=null)preferenceChanged(null,false,true);});
            }
            return height;
        }
        @Override public float getMaximumSpan(int axis){return axis==X_AXIS?Integer.MAX_VALUE:getPreferredSpan(axis);}
        @Override public void paint(java.awt.Graphics graphics,java.awt.Shape allocation){
            super.paint(graphics,allocation);
            if(scroll!=null&&getContainer()!=null&&!getContainer().isShowing()){
                // ComponentView's AWT wrapper cannot paint children without a display peer
                var component=(java.awt.Container)getComponent();layout(component);var bounds=allocation.getBounds();var local=graphics.create(bounds.x,bounds.y,bounds.width,bounds.height);
                try{component.paint(local);}finally{local.dispose();}
            }
        }
        private static void layout(java.awt.Container container){
            container.doLayout();for(var child:container.getComponents())if(child instanceof java.awt.Container nested)layout(nested);
        }
    }

    /** Parse every embedded block before attaching views; no component or EDT work here. */
    static HTMLDocument prepare(String html) throws java.io.IOException,javax.swing.text.BadLocationException {
        return prepare(html,()->false);
    }
    static HTMLDocument prepare(String html,java.util.function.BooleanSupplier cancelled) throws java.io.IOException,javax.swing.text.BadLocationException {
        var kit=new MarkdownPreviewHtmlKit();var document=(HTMLDocument)kit.createDefaultDocument();
        kit.read(new java.io.StringReader(html),document,0);
        int styleStart=html.indexOf("<style>"),styleEnd=html.indexOf("</style>");
        if(styleStart>=0&&styleEnd>styleStart)document.putProperty(BLOCK_CSS,html.substring(styleStart+7,styleEnd));
        var blocks=new java.util.HashMap<Integer,HTMLDocument>();
        var elements=new javax.swing.text.ElementIterator(document);int end=-1;
        for(var element=elements.first();element!=null;element=elements.next()){
            if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("preview superseded");
            if(element.getStartOffset()<end)continue;
            Object tag=element.getAttributes().getAttribute(javax.swing.text.StyleConstants.NameAttribute);
            if(tag==javax.swing.text.html.HTML.Tag.PRE||tag==javax.swing.text.html.HTML.Tag.TABLE){
                blocks.put(element.getStartOffset(),blockDocument(document,element));end=element.getEndOffset();
            }
        }
        document.putProperty(PREPARED_BLOCKS,blocks);return document;
    }
    private static HTMLDocument blockDocument(HTMLDocument parent,javax.swing.text.Element element) throws java.io.IOException,javax.swing.text.BadLocationException {
        var html=new java.io.StringWriter();
        var writer=new javax.swing.text.html.HTMLWriter(html,parent,element.getStartOffset(),Math.min(parent.getLength(),element.getEndOffset())-element.getStartOffset()){
            // traverse only this block, rather than walking the full document once per block
            @Override protected javax.swing.text.ElementIterator getElementIterator(){return new javax.swing.text.ElementIterator(element);}
        };
        writer.write();var kit=new MarkdownPreviewHtmlKit(true);var child=(HTMLDocument)kit.createDefaultDocument();
        child.setBase(parent.getBase());
        // flatten generated CSS: nested linked sheets multiply inherited attribute lookups in Swing
        if(parent.getProperty(BLOCK_CSS) instanceof String css)child.getStyleSheet().addRule(css);
        else {child.getStyleSheet().removeStyleSheet(kit.getStyleSheet());child.getStyleSheet().addStyleSheet(parent.getStyleSheet());}
        kit.read(new java.io.StringReader(html.toString()),child,0);child.getStyleSheet().addRule("body{margin:0;padding:0;}");return child;
    }

    @Override public Document createDefaultDocument() {
        // Match HTMLEditorKit's factory, including its isolated style sheet and parser settings.
        StyleSheet styles = new StyleSheet();
        styles.addStyleSheet(getStyleSheet());
        HTMLDocument document = new HTMLDocument(styles) {
            @Override public ParserCallback getReader(int position) {
                Object description = getProperty(Document.StreamDescriptionProperty);
                if (description instanceof URL url) setBase(url);
                return new HTMLReader(position) {
                    @Override protected void addContent(char[] data, int offset, int length,
                                                        boolean impliedParagraph) {
                        // JDK 21 ElementSpec defensively copies data.length, not length.
                        // preContent passes the whole block once per line. Pass exactly the
                        // requested range; leave text, attributes and paragraph handling to Swing.
                        if (offset != 0 || length != data.length) {
                            data = Arrays.copyOfRange(data, offset, offset + length);
                            offset = 0;
                        }
                        super.addContent(data, offset, length, impliedParagraph);
                    }
                };
            }
        };
        document.setParser(getParser());
        document.setAsynchronousLoadPriority(4);
        document.setTokenThreshold(100);
        return document;
    }
}
