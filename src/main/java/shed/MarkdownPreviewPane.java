package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.KeyListener;
import java.awt.geom.Rectangle2D;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JScrollBar;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;

final class MarkdownPreviewPane extends JPanel {
    private static final int RENDER_DEBOUNCE_MS = 120;
    private static final java.util.regex.Pattern MEDIA_FENCE=java.util.regex.Pattern.compile("(?im)^ {0,3}(?:`{3,}|~{3,})[ \t]*(?:mermaid|math)\\b");
    private static final int MAX_DEFERRED_SCROLL_SYNCS = 3;
    private final FileBuffer source;
    private final Supplier<Font> fontSupplier;
    private final Supplier<Color> backgroundSupplier;
    private final Supplier<Color> foregroundSupplier;
    private final Consumer<String> linkHandler;
    private final Runnable focusHandler;
    private final BooleanSupplier scrollSyncEnabled;
    private final EditorPane sourcePane;
    private final JLabel title;
    private final JEditorPane preview;
    private final JScrollPane scrollPane;
    private final MarkdownPreviewAssets assets;
    private final MarkdownVideoRegistry videos;
    private final Timer renderTimer;
    private final DocumentListener sourceListener;
    private final CaretListener sourceCaretListener;
    private final java.awt.event.AdjustmentListener sourceScrollListener;
    private String html = "";
    private volatile boolean disposed;
    private boolean rendering;
    private volatile long renderGeneration;
    private java.util.concurrent.ThreadPoolExecutor renderWorker;
    private long renderedRevision=-1;
    boolean currentForAgent(){return !disposed && renderedRevision==source.documentRevision() && !renderTimer.isRunning() && !rendering;}
    javax.swing.JComponent viewportForAgent(){return scrollPane.getViewport();}
    private boolean syncQueued;
    private boolean syncToCaret;
    private int deferredScrollSyncs;

    MarkdownPreviewPane(FileBuffer source, Supplier<Font> fontSupplier, Supplier<Color> backgroundSupplier,
                        Supplier<Color> foregroundSupplier, Consumer<String> linkHandler, Runnable focusHandler,
                        BooleanSupplier scrollSyncEnabled, BooleanSupplier remoteImagesEnabled, EditorPane sourcePane, KeyListener editorKeyListener) {
        super(new BorderLayout());
        this.source = source;
        this.fontSupplier = fontSupplier;
        this.backgroundSupplier = backgroundSupplier;
        this.foregroundSupplier = foregroundSupplier;
        this.linkHandler = linkHandler;
        this.focusHandler = focusHandler;
        this.scrollSyncEnabled = scrollSyncEnabled;
        this.sourcePane = sourcePane;
        assets = new MarkdownPreviewAssets(remoteImagesEnabled, () -> SwingUtilities.invokeLater(this::scheduleRender));
        title = new JLabel("Markdown Preview — " + source.getDisplayName(), SwingConstants.LEADING);
        title.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 10));
        videos=new MarkdownVideoRegistry(source::getFile,remoteImagesEnabled,linkHandler,focusHandler);
        preview = new JEditorPane();
        preview.putClientProperty(MarkdownPreviewHtmlKit.FOCUS_HANDLER,focusHandler);
        preview.putClientProperty(MarkdownPreviewHtmlKit.KEY_HANDLER,editorKeyListener);
        preview.setEditorKit(new MarkdownPreviewHtmlKit(videos));
        preview.setEditable(false);
        preview.addKeyListener(editorKeyListener);
        preview.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        preview.getAccessibleContext().setAccessibleName("Markdown Preview");
        preview.addHyperlinkListener(event -> {
            if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
            String href = event.getDescription();
            if (href != null && href.startsWith("#")) {
                preview.scrollToReference(href.substring(1));
            } else if (href != null) {
                linkHandler.accept(href);
            }
        });
        preview.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusGained(java.awt.event.FocusEvent event) { focusHandler.run(); }
        });
        preview.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent event) { focusHandler.run(); }
        });
        scrollPane = new JScrollPane(preview);
        scrollPane.getViewport().addChangeListener(event->videos.visibilityChanged());
        add(title, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
        renderTimer = new Timer(RENDER_DEBOUNCE_MS, event -> renderNow());
        renderTimer.setRepeats(false);
        sourceListener = new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { scheduleRender(); }
            @Override public void removeUpdate(DocumentEvent event) { scheduleRender(); }
            @Override public void changedUpdate(DocumentEvent event) { scheduleRender(); }
        };
        source.getDocument().addDocumentListener(sourceListener);
        sourceCaretListener = event -> queueSourceSync(true);
        sourceScrollListener = event -> queueSourceSync(false);
        sourcePane.getTextArea().addCaretListener(sourceCaretListener);
        sourcePane.getScrollPane().getVerticalScrollBar().addAdjustmentListener(sourceScrollListener);
        refreshAppearance();
    }

    private Font readingFont(){var font=fontSupplier.get();return font.deriveFont(font.getSize2D()*16f/13f);}

    void refreshAppearance() {
        if (disposed) return;
        Font font = readingFont();
        Color background = backgroundSupplier.get();
        Color foreground = foregroundSupplier.get();
        title.setFont(fontSupplier.get());
        title.setBackground(background);
        title.setForeground(foreground);
        title.setOpaque(true);
        preview.setFont(font);
        preview.setBackground(background);
        preview.setForeground(foreground);
        renderNow();
    }

    void refreshNow() {
        if (!disposed) renderNow();
    }

    String getHtml() {
        return html;
    }

    void imageSettings(Runnable openSettings) {
        var header=new JPanel(new BorderLayout());header.add(title,BorderLayout.CENTER);
        var button=new javax.swing.JButton("Image settings");button.setName("markdown.imageSettings");
        button.setToolTipText("Configure Markdown preview remote images; opening settings does not enable requests.");
        button.addActionListener(event->openSettings.run());header.add(button,BorderLayout.EAST);add(header,BorderLayout.NORTH);
    }

    void requestPreviewFocus() {
        preview.requestFocusInWindow();
    }

    void disposePreview() {
        if (disposed) return;
        disposed = true;
        videos.close();
        renderTimer.stop();
        source.getDocument().removeDocumentListener(sourceListener);
        sourcePane.getTextArea().removeCaretListener(sourceCaretListener);
        sourcePane.getScrollPane().getVerticalScrollBar().removeAdjustmentListener(sourceScrollListener);
        renderGeneration++;
        if(renderWorker==null)assets.close();
        else {
            // the active render owns the cache until it finishes; close it on the same worker
            renderWorker.getQueue().clear();renderWorker.execute(assets::close);renderWorker.shutdown();
        }
    }

    private void scheduleRender() {
        if (!disposed) renderTimer.restart();
    }

    private void renderNow() {
        if (disposed) return;
        renderTimer.stop();
        int scrollPosition = scrollPane.getVerticalScrollBar().getValue();
        Font font = readingFont();
        Color background = backgroundSupplier.get();
        Color foreground = foregroundSupplier.get();
        title.setText("Markdown Preview — " + source.getDisplayName());
        String content=source.getFullContent();String name=source.getDisplayName();java.io.File file=source.getFile();
        long revision=source.documentRevision(),generation=++renderGeneration;
        boolean backgroundRender=content.length()>16_384||content.indexOf('$')>=0||content.contains("\\(")||content.contains("\\[")||MEDIA_FENCE.matcher(content).find();
        if(!backgroundRender){
            rendering=false;
            applyRender(MarkdownPreviewRenderer.render(content,name,font,background,foreground,assets,file),null,revision,generation,scrollPosition);
            return;
        }
        rendering=true;
        if(renderWorker==null)renderWorker=new java.util.concurrent.ThreadPoolExecutor(1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(1),task->{var thread=new Thread(task,"shed-markdown-render");thread.setDaemon(true);return thread;},
            new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
        renderWorker.execute(()->{
            try {
                if(disposed||generation!=renderGeneration)return;
                String result=MarkdownPreviewRenderer.render(content,name,font,background,foreground,assets,file);
                if(disposed||generation!=renderGeneration)return;
                var document=MarkdownPreviewHtmlKit.prepare(result,()->disposed||generation!=renderGeneration);
                SwingUtilities.invokeLater(()->applyRender(result,document,revision,generation,scrollPosition));
            }catch(Exception error){
                SwingUtilities.invokeLater(()->{
                    if(disposed||generation!=renderGeneration)return;
                    rendering=false;title.setText("Markdown Preview — "+name+" (render failed)");title.setToolTipText(error.getMessage());
                });
            }
        });
    }

    private void applyRender(String result,javax.swing.text.Document document,long revision,long generation,int scrollPosition){
        if(disposed||generation!=renderGeneration||revision!=source.documentRevision())return;
        rendering=false;title.setToolTipText(null);
        if(!result.equals(html)){
            html=result;
            if(document==null){
                try{document=MarkdownPreviewHtmlKit.prepare(html);}
                catch(java.io.IOException|javax.swing.text.BadLocationException error){throw new IllegalStateException("Cannot parse generated preview",error);}
            }
            videos.begin(document);try{preview.setDocument(document);}finally{videos.end();}
        }
        renderedRevision=revision;
        if (isScrollSyncEnabled()) queueSourceSync(false);
        else SwingUtilities.invokeLater(()->{if(!disposed&&generation==renderGeneration)scrollPane.getVerticalScrollBar().setValue(scrollPosition);});
    }

    int getVerticalScrollPosition() {
        return scrollPane.getVerticalScrollBar().getValue();
    }

    private boolean isScrollSyncEnabled() {
        return scrollSyncEnabled != null && scrollSyncEnabled.getAsBoolean();
    }

    private void queueSourceSync(boolean caret) {
        if (disposed || !isScrollSyncEnabled()) return;
        if (!syncQueued) {
            syncQueued = true;
            syncToCaret = caret;
            SwingUtilities.invokeLater(this::runQueuedSourceSync);
        } else if (!caret) {
            syncToCaret = false;
        }
    }

    private void runQueuedSourceSync() {
        syncQueued = false;
        if (disposed || !isScrollSyncEnabled()) return;
        if (syncPreviewToSource(syncToCaret)) {
            deferredScrollSyncs = 0;
            return;
        }
        if (deferredScrollSyncs++ < MAX_DEFERRED_SCROLL_SYNCS) {
            queueSourceSync(syncToCaret);
        }
    }

    /**
     * The HTML view may not have its scroll range when a source event first
     * arrives, particularly while a newly created split is being laid out.
     * Returning false lets the bounded deferred path retry after Swing has had
     * a chance to size the viewport.
     */
    private boolean syncPreviewToSource(boolean caret) {
        if (disposed || !isScrollSyncEnabled()) return true;
        JScrollBar sourceBar = sourcePane.getScrollPane().getVerticalScrollBar();
        JScrollBar previewBar = scrollPane.getVerticalScrollBar();
        int sourceMaximum = Math.max(0, sourceBar.getMaximum() - sourceBar.getVisibleAmount());
        int previewMaximum = Math.max(0, previewBar.getMaximum() - previewBar.getVisibleAmount());
        if (previewMaximum == 0) {
            establishPreviewScrollRange();
            previewMaximum = Math.max(0, previewBar.getMaximum() - previewBar.getVisibleAmount());
        }
        if (previewMaximum == 0) {
            preview.revalidate();
            scrollPane.revalidate();
            return false;
        }
        int sourcePosition = caret ? caretVerticalPosition(sourceMaximum) : sourceBar.getValue();
        double progress = sourceMaximum == 0 ? caretDocumentProgress() : (double) sourcePosition / sourceMaximum;
        previewBar.setValue((int) Math.round(Math.max(0.0, Math.min(1.0, progress)) * previewMaximum));
        return true;
    }

    private void establishPreviewScrollRange() {
        Dimension preferred = preview.getPreferredSize();
        if (preferred.height <= 0) return;
        Dimension extent = scrollPane.getViewport().getExtentSize();
        int width = extent.width > 0 ? extent.width : Math.max(1, preferred.width);
        preview.setSize(width, Math.max(1, preferred.height));
        scrollPane.doLayout();
        JScrollBar bar = scrollPane.getVerticalScrollBar();
        if (bar.getMaximum() - bar.getVisibleAmount() > 0) return;

        // An unshown Swing split can report no viewport range even though this
        // preview has rendered content. Seed a temporary model range from the
        // source line count so source synchronization is not dropped before
        // the first real layout replaces it with the HTML view's range.
        Font previewFont = preview.getFont();
        if (previewFont == null) previewFont = new Font(Font.DIALOG, Font.PLAIN, 13);
        int lineHeight = Math.max(1, preview.getFontMetrics(previewFont).getHeight());
        long lineCount = Math.max(1L, source.getFullContent().lines().count());
        long estimatedHeight = Math.min(Integer.MAX_VALUE - 1L, lineCount * (long) lineHeight);
        int visible = Math.max(0, bar.getVisibleAmount());
        int maximum = Math.max(bar.getMaximum(), visible + (int) Math.max(1L, estimatedHeight));
        bar.setMaximum(maximum);
    }

    private int caretVerticalPosition(int sourceMaximum) {
        try {
            Rectangle2D bounds = sourcePane.getTextArea().modelToView2D(sourcePane.getTextArea().getCaretPosition());
            if (bounds != null) return Math.min(sourceMaximum, Math.max(0, (int) Math.round(bounds.getY())));
        } catch (javax.swing.text.BadLocationException ignored) {
        }
        return (int) Math.round(caretDocumentProgress() * sourceMaximum);
    }

    private double caretDocumentProgress() {
        int length = sourcePane.getTextArea().getDocument().getLength();
        return length == 0 ? 0.0 : (double) sourcePane.getTextArea().getCaretPosition() / length;
    }
}
