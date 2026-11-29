package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.*;
import org.junit.jupiter.api.Test;

/** Real components with a fake backend: no native process, download, audio device or window. */
class MarkdownVideoTest {
    private static void layout(Container owner){owner.doLayout();for(var child:owner.getComponents())if(child instanceof Container nested)layout(nested);}
    private static <T> T find(Container owner,Class<T> type){for(var child:owner.getComponents()){if(type.isInstance(child))return type.cast(child);if(child instanceof Container nested){var value=find(nested,type);if(value!=null)return value;}}return null;}
    @Test void normalPreviewCreatesALazyPlayerAndRetainsItAcrossUnchangedMediaRefreshes()throws Exception{
        var buffer=new FileBuffer((String)null);var holder=new MarkdownPreviewPane[1];var original=new MarkdownVideoPanel[1];
        SwingUtilities.invokeAndWait(()->{
            buffer.setContent("# Video\n\n<video src=\"movie.mp4\" muted controls></video>\n");var area=new JTextArea();area.setDocument(buffer.getDocument());var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);
            holder[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->Color.BLACK,s->{},()->{},()->false,()->false,source,null);holder[0].setSize(800,700);layout(holder[0]);
            var image=new BufferedImage(800,700,1);holder[0].paint(image.createGraphics());layout(holder[0]);original[0]=find(holder[0],MarkdownVideoPanel.class);assertNotNull(original[0]);assertEquals(VideoPlayer.State.IDLE,original[0].player().snapshot().state());assertTrue(original[0].player().snapshot().muted());
            buffer.setContent("# Changed heading\n\n<video src=\"movie.mp4\" muted controls></video>\n");holder[0].refreshNow();layout(holder[0]);holder[0].paint(image.createGraphics());assertSame(original[0],find(holder[0],MarkdownVideoPanel.class));
            buffer.setContent("# No video\n");holder[0].refreshNow();assertEquals(VideoPlayer.State.CLOSED,original[0].player().snapshot().state());holder[0].disposePreview();
        });
    }
    @Test void realProgressAndCancelAreVisibleWithoutWaitingForTheBackend()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        VideoBackend backend=new VideoBackend(){
            public Media prepare(String source,java.io.File doc,boolean remote,VideoCancellation token,Consumer<VideoDownload.Progress> progress)throws Exception{progress.accept(new VideoDownload.Progress("Loading video",50,100));entered.countDown();release.await(3,TimeUnit.SECONDS);token.check();throw new AssertionError("cancelled work must not continue");}
            public void video(Media media,double position,boolean continuous,VideoCancellation token,Consumer<Frame> frames){throw new AssertionError("decoder must remain lazy");}
            public void audio(Media media,double position,VideoCancellation token,Consumer<byte[]> bytes){throw new AssertionError("no audio");}
            public void close(){}
        };
        var panel=new MarkdownVideoPanel[1];
        try{
            SwingUtilities.invokeAndWait(()->{panel[0]=new MarkdownVideoPanel("fixture",null,()->false,true,s->{},()->{},backend);var play=findButton(panel[0],"markdown.video.play");play.doClick(0);assertEquals(VideoPlayer.State.LOADING,panel[0].player().snapshot().state());});
            assertTrue(entered.await(3,TimeUnit.SECONDS));SwingUtilities.invokeAndWait(()->{});
            SwingUtilities.invokeAndWait(()->{assertEquals(50,find(panel[0],JProgressBar.class).getValue());findButton(panel[0],"markdown.video.cancel").doClick(0);assertEquals(VideoPlayer.State.IDLE,panel[0].player().snapshot().state());var retry=findButton(panel[0],"markdown.video.play");assertTrue(retry.isEnabled());retry.doClick(0);assertEquals(VideoPlayer.State.LOADING,panel[0].player().snapshot().state());panel[0].pause();assertEquals(VideoPlayer.State.IDLE,panel[0].player().snapshot().state());});
        }finally{release.countDown();if(panel[0]!=null)SwingUtilities.invokeAndWait(panel[0]::close);}
    }
    private static JButton findButton(Container owner,String name){for(var child:owner.getComponents()){if(child instanceof JButton b&&name.equals(b.getName()))return b;if(child instanceof Container nested){var result=findButton(nested,name);if(result!=null)return result;}}return null;}
}
