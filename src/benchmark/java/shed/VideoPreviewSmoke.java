package shed;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Explicit native media qualification: fixed local decoder commands and headless Swing only. */
public final class VideoPreviewSmoke {
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void waitFor(BooleanSupplier condition,int seconds)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);while(!condition.getAsBoolean()){if(System.nanoTime()>end)throw new AssertionError("media condition timed out");Thread.sleep(30);}}
    private static void layout(Container root){root.doLayout();for(var child:root.getComponents())if(child instanceof Container nested)layout(nested);}
    private static void capture(Component component,int width,int height,Path path)throws Exception{var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();try{component.paint(graphics);}finally{graphics.dispose();}ImageIO.write(image,"png",path.toFile());}
    private static <T> T find(Container owner,Class<T> type){for(var child:owner.getComponents()){if(type.isInstance(child))return type.cast(child);if(child instanceof Container nested){var value=find(nested,type);if(value!=null)return value;}}return null;}
    public static void main(String[] args)throws Exception{
        Path movie=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath(),audio=Path.of(args[2]).toRealPath();Files.createDirectories(output);
        var bootstrap=new VideoCancellation();var tools=VideoRuntime.install(output.resolve("runtime"),VideoRuntime.platform(System.getProperty("os.name"),System.getProperty("os.arch")),bootstrap,p->System.out.println("RUNTIME "+p.bytes()+" "+p.total()));
        var backend=new FfmpegVideoBackend(tools);var preparation=new VideoCancellation();var media=backend.prepare(movie.toUri().toString(),null,false,preparation,p->{});
        require(media.width()==2880&&media.height()==1750,"expected the original README recording");require(!media.audio(),"README clip should have no audio");
        var count=new AtomicInteger();var last=new AtomicReference<BufferedImage>();var player=new VideoPlayer(movie.toUri().toString(),null,()->false,true,s->{},frame->{last.set(frame);count.incrementAndGet();},new FfmpegVideoBackend(tools),()->{throw new AssertionError("silent clip must not open an audio device");});
        try{
            player.play();waitFor(()->count.get()>=6,15);player.pause();require(player.snapshot().state()==VideoPlayer.State.PAUSED,"pause state");int paused=count.get();Thread.sleep(250);require(count.get()==paused,"paused decoder delivered more frames");
            player.seek(20);waitFor(()->count.get()>paused,10);require(Math.abs(player.snapshot().position()-20)<.2,"seek position");require(last.get().getWidth()<=1280&&last.get().getHeight()<=720,"decode resolution bound");ImageIO.write(last.get(),"png",output.resolve("decoded-frame.png").toFile());
            player.play();int resumed=count.get();waitFor(()->count.get()>=resumed+6,10);player.cancel();require(player.snapshot().position()>=20,"cancel retains playback position");
        }finally{player.close();backend.close();preparation.close();}
        var audioBackend=new FfmpegVideoBackend(tools);var audioToken=new VideoCancellation();try{
            var info=audioBackend.prepare(audio.toUri().toString(),null,false,audioToken,p->{});require(info.audio(),"audio fixture stream missing");var bytes=new AtomicLong();audioBackend.audio(info,0,audioToken,samples->bytes.addAndGet(samples.length));require(bytes.get()>48000,"AAC did not decode to PCM");System.out.println("AUDIO_BYTES "+bytes.get());
        }finally{audioToken.close();audioBackend.close();}
        var panel=new MarkdownVideoPanel[1];
        SwingUtilities.invokeAndWait(()->{SwingTextRendering.install();WorkbenchStyle.install(new ConfigManager());panel[0]=new MarkdownVideoPanel(movie.toUri().toString(),null,()->false,true,s->{},()->{},new FfmpegVideoBackend(tools));panel[0].setSize(850,570);layout(panel[0]);findButton(panel[0],"markdown.video.play").doClick(0);});
        try{
            waitFor(()->panel[0].player().snapshot().state()==VideoPlayer.State.PLAYING&&panel[0].player().snapshot().position()>.5,15);
            SwingUtilities.invokeAndWait(()->{try{layout(panel[0]);var image=new BufferedImage(850,570,BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();try{panel[0].paint(graphics);}finally{graphics.dispose();}ImageIO.write(image,"png",output.resolve("player.png").toFile());findButton(panel[0],"markdown.video.play").doClick(0);require(panel[0].player().snapshot().state()==VideoPlayer.State.PAUSED,"real pause button");}catch(Exception error){throw new RuntimeException(error);}});
        }finally{SwingUtilities.invokeAndWait(panel[0]::close);}
        waitFor(()->FfmpegVideoBackend.activeProcesses()==0,10);System.out.println("ACTIVE_DECODERS "+FfmpegVideoBackend.activeProcesses());
        // Exercise the exact network loader and native player binding through the real Markdown pane.
        Path doc=output.resolve("video.md");Files.writeString(doc,"# Video\n\n<video src=\"https://github.com/user-attachments/assets/b50cf84d-e22a-486f-b8a3-20bb517b222c\" muted controls></video>\n");
        var buffer=new FileBuffer(doc.toFile());var preview=new MarkdownPreviewPane[1];var bound=new MarkdownVideoPanel[1];var sawProgress=new AtomicBoolean();
        SwingUtilities.invokeAndWait(()->{var area=new JTextArea();area.setDocument(buffer.getDocument());var source=new EditorPane(area,null,new JScrollPane(area),null);source.setBuffer(buffer);preview[0]=new MarkdownPreviewPane(buffer,()->new Font(Font.DIALOG,0,13),()->Color.WHITE,()->Color.BLACK,s->{},()->{},()->false,()->true,source,null);preview[0].setSize(900,850);layout(preview[0]);var image=new BufferedImage(900,850,1);var initial=image.createGraphics();try{preview[0].paint(initial);}finally{initial.dispose();}bound[0]=find(preview[0],MarkdownVideoPanel.class);require(bound[0]!=null,"video did not bind to native preview");});
        SwingUtilities.invokeAndWait(()->{try{layout(preview[0]);capture(preview[0],900,850,output.resolve("initial-player.png"));}catch(Exception error){throw new RuntimeException(error);}System.out.println("VIEWPORT_INITIAL "+find(preview[0],JScrollPane.class).getViewport().getViewPosition());findButton(bound[0],"markdown.video.play").doClick(0);});
        try{
            waitFor(()->{var state=bound[0].player().snapshot();if(state.state()==VideoPlayer.State.FAILED)throw new AssertionError(state.message());return state.bytes()>65536&&state.total()>state.bytes();},30);
            SwingUtilities.invokeAndWait(()->{try{capture(preview[0],900,850,output.resolve("loading-progress.png"));System.out.println("VIEWPORT_LOADING "+find(preview[0],JScrollPane.class).getViewport().getViewPosition());}catch(Exception error){throw new RuntimeException(error);}findButton(bound[0],"markdown.video.cancel").doClick(0);require(bound[0].player().snapshot().state()==VideoPlayer.State.IDLE,"download cancellation must be immediate");});
            SwingUtilities.invokeAndWait(()->{require(findButton(bound[0],"markdown.video.play").isEnabled(),"retry should be available after cancel");findButton(bound[0],"markdown.video.play").doClick(0);});
            System.out.println("NETWORK_CANCEL_RETRY true");
            var delays=new java.util.ArrayList<Double>();
            waitFor(()->{long queued=System.nanoTime();try{SwingUtilities.invokeAndWait(()->{});}catch(Exception error){throw new RuntimeException(error);}delays.add((System.nanoTime()-queued)/1e6);var state=bound[0].player().snapshot();if(state.bytes()>0&&state.total()>state.bytes())sawProgress.set(true);if(state.state()==VideoPlayer.State.FAILED)throw new AssertionError(state.message());return state.state()==VideoPlayer.State.PLAYING&&state.position()>.5;},60);
            require(sawProgress.get(),"no real download progress observed");
            delays.sort(Double::compare);double p95=delays.get(Math.min(delays.size()-1,(int)(delays.size()*.95))),maximum=delays.getLast();System.out.printf(java.util.Locale.ROOT,"EDT_PING samples=%d p95=%.3fms max=%.3fms%n",delays.size(),p95,maximum);require(p95<100&&maximum<500,"EDT unresponsive under media load");
            SwingUtilities.invokeAndWait(()->{try{layout(preview[0]);var image=new BufferedImage(900,850,1);var graphics=image.createGraphics();try{preview[0].paint(graphics);}finally{graphics.dispose();}ImageIO.write(image,"png",output.resolve("native-preview.png").toFile());}catch(Exception error){throw new RuntimeException(error);}});
            require(!buffer.isModified(),"video playback changed source");System.out.println("LIVE_PROGRESS true");System.out.println("VIEWPORT_PLAYING "+find(preview[0],JScrollPane.class).getViewport().getViewPosition());
        }finally{SwingUtilities.invokeAndWait(preview[0]::disposePreview);}
        waitFor(()->FfmpegVideoBackend.activeProcesses()==0,10);bootstrap.close();System.out.println("VIDEO_SMOKE_PASS");
    }
    private static JButton findButton(Container owner,String name){for(var child:owner.getComponents()){if(child instanceof JButton button&&name.equals(button.getName()))return button;if(child instanceof Container nested){var value=findButton(nested,name);if(value!=null)return value;}}return null;}
}
