package shed;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.sound.sampled.*;

/** Worker-owned decoding and an immediate, generation-checked playback state. */
final class VideoPlayer implements AutoCloseable {
    enum State { IDLE, LOADING, PLAYING, PAUSED, ENDED, FAILED, CLOSED }
    record Snapshot(State state,String message,long bytes,long total,double position,double duration,boolean muted,boolean audio) { }
    interface AudioOutput extends AutoCloseable {void write(byte[] bytes)throws Exception;@Override void close();}
    interface AudioFactory {AudioOutput open()throws Exception;}
    private final VideoBackend backend;
    private final String source;private final File document;private final java.util.function.BooleanSupplier remoteAllowed;
    private final Consumer<Snapshot> changes;private final Consumer<BufferedImage> frames;private final AudioFactory audioFactory;
    private final ExecutorService workers=Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("shed-video-",0).factory());
    private VideoCancellation token=new VideoCancellation(),audioToken=new VideoCancellation();
    private VideoBackend.Media media;
    private State state=State.IDLE;private String message="Load video to play",audioNotice="";
    private long bytes,total=-1,generation,clockStart;private double position;private boolean muted;private volatile boolean closed;
    VideoPlayer(String source,File document,java.util.function.BooleanSupplier remoteAllowed,boolean muted,Consumer<Snapshot> changes,Consumer<BufferedImage> frames){this(source,document,remoteAllowed,muted,changes,frames,new FfmpegVideoBackend(),VideoPlayer::sound);}
    VideoPlayer(String source,File document,java.util.function.BooleanSupplier remoteAllowed,boolean muted,Consumer<Snapshot> changes,Consumer<BufferedImage> frames,VideoBackend backend,AudioFactory audioFactory){
        this.source=source;this.document=document;this.remoteAllowed=remoteAllowed;this.muted=muted;this.changes=changes;this.frames=frames;this.backend=backend;this.audioFactory=audioFactory;
    }
    synchronized Snapshot snapshot(){return new Snapshot(state,message,bytes,total,currentPosition(),media==null?0:media.duration(),muted,media!=null&&media.audio());}
    private double currentPosition(){return media==null?position:Math.min(media.duration(),position+(state==State.PLAYING&&clockStart>0?(System.nanoTime()-clockStart)/1e9:0));}
    private void publish(){changes.accept(snapshot());}
    synchronized void play(){
        if(closed||state==State.PLAYING||state==State.LOADING)return;
        if(media!=null){if(state==State.ENDED)position=0;decode(true);return;}
        token.close();token=new VideoCancellation();var cancellation=token;long request=++generation;state=State.LOADING;message="Loading video";bytes=0;total=-1;publish();
        workers.execute(()->{
            try{
                var prepared=backend.prepare(source,document,remoteAllowed.getAsBoolean(),cancellation,progress->{synchronized(this){if(closed||request!=generation)return;message=progress.stage();bytes=progress.bytes();total=progress.total();publish();}});
                synchronized(this){if(closed||request!=generation)return;media=prepared;position=0;decode(true);}
            }catch(Exception error){failure(request,error);}
        });
    }
    synchronized void pause(){if(closed||state!=State.PLAYING)return;position=currentPosition();clockStart=0;++generation;token.close();audioToken.close();state=State.PAUSED;message="Paused";publish();}
    synchronized void cancel(){if(closed)return;position=currentPosition();++generation;token.close();audioToken.close();clockStart=0;state=media==null?State.IDLE:State.PAUSED;message=media==null?"Load cancelled":"Paused";bytes=0;total=-1;publish();}
    synchronized void seek(double seconds){if(closed||media==null||!Double.isFinite(seconds))return;boolean playing=state==State.PLAYING;position=Math.max(0,Math.min(Math.max(0,media.duration()-1d/30),seconds));clockStart=0;decode(playing);}
    synchronized void muted(boolean value){if(closed)return;muted=value;audioNotice="";audioToken.close();if(!muted&&state==State.PLAYING)startAudio(token,generation,currentPosition());publish();}
    private void decode(boolean continuous){
        token.close();audioToken.close();token=new VideoCancellation();var cancellation=token;long request=++generation;double from=position;var prepared=media;
        state=continuous?State.PLAYING:State.PAUSED;message=continuous?"Starting playback":"Seeking";clockStart=0;publish();
        workers.execute(()->{
            try{
                backend.video(prepared,from,continuous,cancellation,frame->{
                    synchronized(this){if(closed||request!=generation||cancellation.cancelled())return;if(continuous&&clockStart==0){clockStart=System.nanoTime();if(!muted)startAudio(cancellation,request,from);}message=continuous?(audioNotice.isEmpty()?"Playing":"Playing — "+audioNotice):"Paused";frames.accept(frame.image());publish();}
                });
                synchronized(this){if(closed||request!=generation||cancellation.cancelled())return;clockStart=0;position=continuous?prepared.duration():from;state=continuous?State.ENDED:State.PAUSED;message=continuous?"Finished":"Paused";audioToken.close();publish();}
            }catch(Exception error){failure(request,error);}
        });
    }
    private void startAudio(VideoCancellation playback,long request,double from){
        if(media==null||!media.audio()||muted)return;audioToken=new VideoCancellation();var audio=audioToken;playback.own(audio);
        workers.execute(()->{
            try(var output=audioFactory.open()){audio.own(output);backend.audio(media,from,audio,samples->{try{audio.check();output.write(samples);}catch(Exception error){throw new CompletionException(error);}});}
            catch(Exception error){synchronized(this){if(!closed&&request==generation&&!audio.cancelled()){audioNotice="audio unavailable";muted=true;message="Playing — audio unavailable";publish();}}}
        });
    }
    private synchronized void failure(long request,Exception error){if(closed||request!=generation||token.cancelled())return;token.close();audioToken.close();state=State.FAILED;clockStart=0;message=error.getMessage()==null?"Video could not be played":error.getMessage();publish();}
    private static AudioOutput sound()throws Exception{
        var format=new AudioFormat(48000,16,2,true,false);var line=AudioSystem.getSourceDataLine(format);line.open(format,16384);line.start();
        return new AudioOutput(){public void write(byte[] bytes){int offset=0;while(offset<bytes.length&&line.isOpen())offset+=line.write(bytes,offset,bytes.length-offset); }public void close(){line.stop();line.flush();line.close();}};
    }
    @Override public synchronized void close(){if(closed)return;closed=true;++generation;token.close();audioToken.close();state=State.CLOSED;workers.shutdown();Thread.ofVirtual().name("shed-video-cleanup").start(()->{try{workers.awaitTermination(15,TimeUnit.SECONDS);}catch(InterruptedException error){Thread.currentThread().interrupt();}backend.close();});}
}
