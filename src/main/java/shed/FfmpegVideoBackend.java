package shed;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Decodes only bounded, local files; decoder network protocols and playlist formats are disabled. */
final class FfmpegVideoBackend implements VideoBackend {
    private Path directory;
    private static final Set<Process> ACTIVE=ConcurrentHashMap.newKeySet();
    static int activeProcesses(){return (int)ACTIVE.stream().filter(Process::isAlive).count();}
    private final VideoRuntime.Tools supplied;
    FfmpegVideoBackend(){this(null);}
    FfmpegVideoBackend(VideoRuntime.Tools tools){supplied=tools;}
    @Override public synchronized Media prepare(String source,File document,boolean remoteAllowed,VideoCancellation cancellation,Consumer<VideoDownload.Progress> progress)throws Exception{
        URI uri=URI.create(source.replace(" ","%20"));Path file;
        if(uri.getScheme()==null){if(document==null)throw new IOException("Save the Markdown file before opening relative videos");file=Path.of(document.getAbsoluteFile().getParentFile().toURI().resolve(uri));}
        else if(uri.getScheme().equalsIgnoreCase("file"))file=Path.of(uri);
        else {
            if(!remoteAllowed)throw new IOException("Remote media is disabled for this preview");
            if(directory==null)directory=Files.createTempDirectory("shed-video-");
            file=directory.resolve("video.media");if(!Files.exists(file))VideoDownload.fetch(uri,file,VideoDownload.MAX_VIDEO_BYTES,"Loading video",false,cancellation,progress);
        }
        if(!Files.isRegularFile(file)||Files.size(file)<1||Files.size(file)>VideoDownload.MAX_VIDEO_BYTES)throw new IOException("Video is missing or exceeds 256 MiB");
        cancellation.check();progress.accept(new VideoDownload.Progress("Preparing video player",0,-1));
        var tools=supplied==null?VideoRuntime.resolve(cancellation,progress):supplied;cancellation.check();
        var args=new ArrayList<String>(List.of(tools.ffprobe().toString(),"-v","error","-protocol_whitelist","file,pipe","-format_whitelist","mov,matroska,webm,avi,mpeg,mpegts","-probesize","8388608","-analyzeduration","5000000","-show_entries","stream=codec_type,width,height:format=duration","-of","json",file.toAbsolutePath().toString()));
        String json=output(args,cancellation);var root=MiniJson.asObject(MiniJson.parseStrict(json));var format=MiniJson.asObject(root.get("format"));double duration=Double.parseDouble(String.valueOf(format.get("duration")));int width=0,height=0;boolean audio=false;
        for(var item:MiniJson.asArray(root.get("streams"))){var stream=MiniJson.asObject(item);if("video".equals(stream.get("codec_type"))&&width==0){width=((Number)stream.get("width")).intValue();height=((Number)stream.get("height")).intValue();}if("audio".equals(stream.get("codec_type")))audio=true;}
        try{return new Media(file,tools,duration,width,height,audio);}catch(IllegalArgumentException error){throw new IOException(error.getMessage(),error);}
    }
    static List<String> input(Media media,double start,boolean realtime){
        var args=new ArrayList<String>(List.of(media.tools().ffmpeg().toString(),"-nostdin","-v","error","-threads","2","-filter_threads","1","-protocol_whitelist","file,pipe","-format_whitelist","mov,matroska,webm,avi,mpeg,mpegts"));
        if(realtime)args.add("-re");args.addAll(List.of("-ss",String.format(Locale.ROOT,"%.6f",Math.max(0,start)),"-i",media.file().toAbsolutePath().toString()));return args;
    }
    static int[] outputSize(Media media){double scale=Math.min(1,Math.min(1280d/media.width(),720d/media.height()));return new int[]{Math.max(2,(int)(media.width()*scale)/2*2),Math.max(2,(int)(media.height()*scale)/2*2)};}
    @Override public void video(Media media,double start,boolean continuous,VideoCancellation cancellation,Consumer<Frame> frames)throws Exception{
        int[] size=outputSize(media);var args=input(media,start,continuous);args.addAll(List.of("-map","0:v:0","-an","-vf","scale="+size[0]+":"+size[1]+",fps=30","-pix_fmt","bgr24","-f","rawvideo"));if(!continuous)args.addAll(List.of("-frames:v","1"));args.add("pipe:1");
        Process process=start(args,cancellation);int frame=0;
        try(var input=process.getInputStream()){
            while(!cancellation.cancelled()){
                var image=new BufferedImage(size[0],size[1],BufferedImage.TYPE_3BYTE_BGR);byte[] pixels=((DataBufferByte)image.getRaster().getDataBuffer()).getData();int offset=0,count;
                while(offset<pixels.length&&(count=input.read(pixels,offset,pixels.length-offset))>=0){cancellation.check();offset+=count;}
                if(offset==0)break;if(offset!=pixels.length)throw new IOException("Video frame was incomplete");
                frames.accept(new Frame(image,Math.min(media.duration(),start+frame++/30d)));if(!continuous)break;
            }
            if(continuous&&process.waitFor()!=0&&!cancellation.cancelled())throw new IOException("This video format could not be played");
            if(frame==0&&!cancellation.cancelled())throw new IOException("This video has no decodable frames");
        }finally{process.destroyForcibly();}
    }
    @Override public void audio(Media media,double start,VideoCancellation cancellation,Consumer<byte[]> samples)throws Exception{
        var args=input(media,start,false);args.addAll(List.of("-map","0:a:0","-vn","-ac","2","-ar","48000","-f","s16le","pipe:1"));Process process=start(args,cancellation);
        try(var input=process.getInputStream()){byte[] bytes=new byte[4096];int count;while((count=input.read(bytes))>=0){cancellation.check();samples.accept(count==bytes.length?bytes:Arrays.copyOf(bytes,count));}if(process.waitFor()!=0&&!cancellation.cancelled())throw new IOException("Video audio could not be decoded");}finally{process.destroyForcibly();}
    }
    private static Process start(List<String> args,VideoCancellation cancellation)throws IOException{
        cancellation.check();var process=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start();ACTIVE.add(process);process.onExit().thenRun(()->ACTIVE.remove(process));cancellation.own(()->process.destroyForcibly());return process;
    }
    private static String output(List<String> args,VideoCancellation cancellation)throws Exception{
        var process=start(args,cancellation);var read=CompletableFuture.supplyAsync(()->{try{return process.getInputStream().readNBytes(65537);}catch(IOException error){throw new CompletionException(error);}},task->Thread.ofVirtual().start(task));
        try{byte[] bytes=read.get(20,TimeUnit.SECONDS);if(!process.waitFor(1,TimeUnit.SECONDS)||process.exitValue()!=0||bytes.length>65536)throw new IOException("Video metadata is unavailable or unsupported");return new String(bytes,StandardCharsets.UTF_8);}finally{process.destroyForcibly();}
    }
    @Override public synchronized void close(){if(directory==null)return;try(var files=Files.walk(directory)){files.sorted(Comparator.reverseOrder()).forEach(path->{try{Files.deleteIfExists(path);}catch(IOException ignored){}});}catch(IOException ignored){}directory=null;}
}
