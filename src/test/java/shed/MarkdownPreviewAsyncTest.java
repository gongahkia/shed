package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.Font;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MarkdownPreviewAsyncTest {
    @TempDir Path temporary;
    @Test void largePreviewLeavesEventQueueFreeAndOnlyInstallsLatestRevision() throws Exception {
        var buffer=new FileBuffer((String)null);
        var holder=new MarkdownPreviewPane[1];
        String table="| Name | Value |\n| --- | --- |\n"+"| first | **value** |\n".repeat(30)+"\n";
        SwingUtilities.invokeAndWait(()->{
            buffer.setContent("# Old\n\n"+table.repeat(350));buffer.setModified(false);
            var area=new JTextArea();area.setDocument(buffer.getDocument());
            var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);
            holder[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->Color.BLACK,h->{},()->{},()->false,()->false,source,null);
            assertFalse(holder[0].currentForAgent());
            // occupy the single pending slot repeatedly; intermediate revisions must be discarded
            for(int i=0;i<4;i++){buffer.setContent("# Intermediate "+i+"\n\n"+table.repeat(50));holder[0].refreshNow();}
            buffer.setContent("# Latest\n\n$\\ce{H2O}$\n\n```mermaid\nflowchart LR\nA-->B\n```\n");holder[0].refreshNow();
        });
        var heartbeat=new CompletableFuture<Void>();SwingUtilities.invokeLater(()->heartbeat.complete(null));
        heartbeat.get(2,TimeUnit.SECONDS);
        try {
            awaitCurrent(holder[0]);
            SwingUtilities.invokeAndWait(()->{
                assertTrue(holder[0].getHtml().contains("id=\"latest\""));
                assertTrue(holder[0].getHtml().contains("alt=\"math\""));assertTrue(holder[0].getHtml().contains("alt=\"Mermaid diagram\""));
                assertFalse(holder[0].getHtml().contains("Intermediate"));assertFalse(buffer.getUndoManager().canUndo());
            });
        }finally{SwingUtilities.invokeAndWait(holder[0]::disposePreview);}
    }
    @Test void longDocumentInstallsCompletelyAndCanPaintItsFinalViewport()throws Exception{
        var buffer=new FileBuffer((String)null);var holder=new MarkdownPreviewPane[1];
        String content=("## A section\n\nA paragraph with **bold**, a [link](https://example.com), and Unicode 日本語.\n\n").repeat(1500)+"\n## Final marker\n";
        SwingUtilities.invokeAndWait(()->{
            buffer.setContent(content);buffer.setModified(false);
            var area=new JTextArea();area.setDocument(buffer.getDocument());var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);
            holder[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->Color.BLACK,h->{},()->{},()->false,()->false,source,null);
            holder[0].setSize(560,700);
        });
        try{
            awaitCurrent(holder[0]);
            SwingUtilities.invokeAndWait(()->{
                try{
                    layout(holder[0]);var scroll=(JScrollPane)java.util.Arrays.stream(holder[0].getComponents()).filter(JScrollPane.class::isInstance).findFirst().orElseThrow();
                    var editor=(JEditorPane)scroll.getViewport().getView();var preferred=editor.getPreferredSize();editor.setSize(scroll.getViewport().getWidth(),preferred.height);layout(holder[0]);
                    assertTrue(editor.getDocument().getText(0,editor.getDocument().getLength()).contains("Final marker"));
                    var bar=scroll.getVerticalScrollBar();assertTrue(bar.getMaximum()>bar.getVisibleAmount());bar.setValue(bar.getMaximum()-bar.getVisibleAmount());layout(holder[0]);
                    var image=new java.awt.image.BufferedImage(560,700,java.awt.image.BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();
                    try{holder[0].paint(graphics);}finally{graphics.dispose();}
                    assertEquals(content,buffer.getFullContent());assertFalse(buffer.isModified());assertFalse(buffer.getUndoManager().canUndo());
                }catch(Exception error){throw new AssertionError(error);}
            });
        }finally{SwingUtilities.invokeAndWait(holder[0]::disposePreview);}
    }
    private static void layout(java.awt.Container owner){owner.doLayout();for(var child:owner.getComponents())if(child instanceof java.awt.Container nested)layout(nested);}
    @Test void disposingPendingPreviewRetiresItsCacheAfterWorkerFinishes() throws Exception {
        var holder=new MarkdownPreviewPane[1];
        SwingUtilities.invokeAndWait(()->{
            var buffer=new FileBuffer((String)null);buffer.setContent("# Pending\n\n$x^2$");
            var area=new JTextArea();area.setDocument(buffer.getDocument());var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);
            holder[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->Color.BLACK,h->{},()->{},()->false,()->false,source,null);
            holder[0].disposePreview();assertFalse(holder[0].currentForAgent());
        });
        var field=MarkdownPreviewPane.class.getDeclaredField("renderWorker");field.setAccessible(true);
        assertTrue(((ExecutorService)field.get(holder[0])).awaitTermination(20,TimeUnit.SECONDS));
        var assets=MarkdownPreviewPane.class.getDeclaredField("assets");assets.setAccessible(true);
        var directory=MarkdownPreviewAssets.class.getDeclaredField("directory");directory.setAccessible(true);
        assertFalse(Files.exists((Path)directory.get(assets.get(holder[0]))));
    }
    private static void awaitCurrent(MarkdownPreviewPane pane)throws Exception {
        var ready=new CompletableFuture<Void>();
        SwingUtilities.invokeAndWait(()->{var timer=new Timer(30,null);timer.addActionListener(e->{if(pane.currentForAgent()){timer.stop();ready.complete(null);}});timer.start();ready.whenComplete((v,error)->SwingUtilities.invokeLater(timer::stop));});
        try{ready.get(25,TimeUnit.SECONDS);}finally{ready.cancel(false);}
    }
}
