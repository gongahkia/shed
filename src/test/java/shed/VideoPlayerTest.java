package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class VideoPlayerTest {
    private static final VideoBackend.Media MEDIA=new VideoBackend.Media(Path.of("fixture.mp4"),new VideoRuntime.Tools(Path.of("unused"),Path.of("unused")),10,320,180,false);
    private static class Fake implements VideoBackend {
        final AtomicInteger prepared=new AtomicInteger();final CountDownLatch started=new CountDownLatch(1),closed=new CountDownLatch(1);
        public Media prepare(String source,java.io.File document,boolean remote,VideoCancellation token,Consumer<VideoDownload.Progress> progress)throws Exception{prepared.incrementAndGet();progress.accept(new VideoDownload.Progress("Loading video",50,100));return MEDIA;}
        public void video(Media media,double start,boolean continuous,VideoCancellation token,Consumer<Frame> frames)throws Exception{started.countDown();frames.accept(new Frame(new BufferedImage(10,10,1),start));while(continuous&&!token.cancelled())Thread.sleep(5);}
        public void audio(Media media,double start,VideoCancellation token,Consumer<byte[]> samples)throws Exception{ }
        public void close(){closed.countDown();}
    }
    private static VideoPlayer player(Fake fake,Consumer<VideoPlayer.Snapshot> state,Consumer<BufferedImage> frames){return new VideoPlayer("fixture.mp4",null,()->false,true,state,frames,fake,()->{throw new AssertionError("silent fixture must not open audio");});}
    @Test void creationIsLazyAndPauseSeekAndCloseHaveExplicitStates()throws Exception{
        var fake=new Fake();var image=new CountDownLatch(1);var player=player(fake,s->{},f->image.countDown());
        try{
            assertEquals(0,fake.prepared.get());assertEquals(VideoPlayer.State.IDLE,player.snapshot().state());player.play();assertTrue(image.await(3,TimeUnit.SECONDS));
            player.pause();assertEquals(VideoPlayer.State.PAUSED,player.snapshot().state());player.seek(4);assertEquals(4,player.snapshot().position(),.1);
            player.seek(Double.NaN);assertEquals(4,player.snapshot().position(),.1);player.muted(false);assertFalse(player.snapshot().muted());player.cancel();assertEquals(VideoPlayer.State.PAUSED,player.snapshot().state());
            assertEquals(1,fake.prepared.get());
        }finally{player.close();}
        assertEquals(VideoPlayer.State.CLOSED,player.snapshot().state());assertTrue(fake.closed.await(3,TimeUnit.SECONDS));
    }
    @Test void cancellationDoesNotWaitForBlockedCleanupAndOldProgressCannotWin()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var cleanupRelease=new CountDownLatch(1);
        var fake=new Fake(){public Media prepare(String source,java.io.File document,boolean remote,VideoCancellation token,Consumer<VideoDownload.Progress> progress)throws Exception{
            prepared.incrementAndGet();token.own(()->cleanupRelease.await(3,TimeUnit.SECONDS));entered.countDown();release.await(3,TimeUnit.SECONDS);progress.accept(new VideoDownload.Progress("obsolete",99,100));return MEDIA;
        }};
        var player=player(fake,s->{},f->{});
        try{
            player.play();assertTrue(entered.await(3,TimeUnit.SECONDS));player.cancel();assertEquals(VideoPlayer.State.IDLE,player.snapshot().state());assertEquals("Load cancelled",player.snapshot().message());
            release.countDown();Thread.sleep(30);assertEquals(VideoPlayer.State.IDLE,player.snapshot().state());assertEquals("Load cancelled",player.snapshot().message());
        }finally{cleanupRelease.countDown();release.countDown();player.close();}
        assertTrue(fake.closed.await(3,TimeUnit.SECONDS));
    }
    @Test void supersededFramesCannotReplaceTheNewSeekPosition()throws Exception{
        var first=new CountDownLatch(1);var release=new CountDownLatch(1);var newer=new CountDownLatch(1);var last=new AtomicReference<BufferedImage>();
        var oldImage=new BufferedImage(10,10,1);var newImage=new BufferedImage(20,20,1);var calls=new AtomicInteger();
        var fake=new Fake(){public void video(Media media,double start,boolean continuous,VideoCancellation token,Consumer<Frame> frames)throws Exception{
            if(calls.incrementAndGet()==1){first.countDown();release.await(3,TimeUnit.SECONDS);frames.accept(new Frame(oldImage,0));}
            else{frames.accept(new Frame(newImage,start));newer.countDown();}
        }};
        var player=player(fake,s->{},last::set);
        try{player.play();assertTrue(first.await(3,TimeUnit.SECONDS));player.pause();player.seek(3);assertTrue(newer.await(3,TimeUnit.SECONDS));release.countDown();Thread.sleep(30);assertSame(newImage,last.get());assertEquals(3,player.snapshot().position(),.1);}finally{release.countDown();player.close();}
    }
    @Test void failedPreparationCanBeRetriedAndReplayReusesPreparedMedia()throws Exception{
        var ready=new LinkedBlockingQueue<VideoPlayer.State>();var count=new AtomicInteger();
        var fake=new Fake(){public Media prepare(String source,java.io.File file,boolean remote,VideoCancellation token,Consumer<VideoDownload.Progress> progress)throws Exception{if(count.incrementAndGet()==1)throw new java.io.IOException("test failure");return MEDIA;}public void video(Media media,double start,boolean continuous,VideoCancellation token,Consumer<Frame> frames){frames.accept(new Frame(new BufferedImage(2,2,1),start));}};
        var player=player(fake,s->ready.offer(s.state()),f->{});
        try{
            player.play();await(ready,VideoPlayer.State.FAILED);player.play();await(ready,VideoPlayer.State.ENDED);player.play();await(ready,VideoPlayer.State.ENDED);assertEquals(2,count.get());
        }finally{player.close();}
    }
    @Test void audioStartsWithTheFirstVideoFrameAndMuteClosesItsOutput()throws Exception{
        var release=new CountDownLatch(1);var opened=new CountDownLatch(1);var audioClosed=new CountDownLatch(1);var videoEntered=new CountDownLatch(1);
        var withAudio=new VideoBackend.Media(MEDIA.file(),MEDIA.tools(),10,320,180,true);
        var fake=new Fake(){
            public Media prepare(String source,java.io.File file,boolean remote,VideoCancellation token,Consumer<VideoDownload.Progress> progress){return withAudio;}
            public void video(Media media,double from,boolean continuous,VideoCancellation token,Consumer<Frame> frames)throws Exception{videoEntered.countDown();release.await(3,TimeUnit.SECONDS);token.check();frames.accept(new Frame(new BufferedImage(2,2,1),from));while(!token.cancelled())Thread.sleep(5);}
            public void audio(Media media,double from,VideoCancellation token,Consumer<byte[]> samples)throws Exception{while(!token.cancelled())Thread.sleep(5);}
        };
        var player=new VideoPlayer("fixture",null,()->false,false,s->{},f->{},fake,()->{opened.countDown();return new VideoPlayer.AudioOutput(){public void write(byte[] bytes){}public void close(){audioClosed.countDown();}};});
        try{
            player.play();assertTrue(videoEntered.await(3,TimeUnit.SECONDS),"video worker entered");assertEquals(1,opened.getCount());
            release.countDown();assertTrue(opened.await(3,TimeUnit.SECONDS),"audio starts after a frame");
            player.muted(true);assertTrue(audioClosed.await(3,TimeUnit.SECONDS),"mute closes audio");assertTrue(player.snapshot().muted());
        }finally{release.countDown();player.close();}
    }
    private static void await(BlockingQueue<VideoPlayer.State> states,VideoPlayer.State expected)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(System.nanoTime()<end){if(states.poll(100,TimeUnit.MILLISECONDS)==expected)return;}fail("missing state "+expected);}
}
