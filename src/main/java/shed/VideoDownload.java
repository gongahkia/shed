package shed;

import java.io.IOException;
import java.net.URI;
import java.net.InetAddress;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Bounded HTTPS downloads with every redirect checked before making the next request. */
final class VideoDownload {
    record Progress(String stage,long bytes,long total) { }
    static final long MAX_VIDEO_BYTES=256L*1024*1024;
    private static final ScheduledExecutorService DEADLINES=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"shed-video-deadline");t.setDaemon(true);return t;});
    private VideoDownload(){ }
    static URI publicHttps(String value)throws IOException{
        URI uri;
        try{uri=URI.create(value);}catch(IllegalArgumentException error){throw new IOException("Invalid media address",error);}
        if(!MarkdownPreviewAssets.isAllowedRemoteImageUri(value))throw new IOException("Video requires a public HTTPS address");
        var addresses=InetAddress.getAllByName(uri.getHost());if(addresses.length==0)throw new IOException("Video host could not be resolved");
        for(var address:addresses){byte[] bytes=address.getAddress();int first=bytes[0]&255;
            if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()||address.isSiteLocalAddress()||address.isMulticastAddress()
                ||bytes.length==16&&(first&254)==252||bytes.length==4&&(first==0||first>=224||first==100&&((bytes[1]&255)&192)==64||first==169&&(bytes[1]&255)==254))throw new IOException("Private network video addresses are unavailable");
        }
        return uri;
    }
    static Path fetch(URI uri,Path destination,long maximum,String stage,boolean archive,VideoCancellation cancellation,Consumer<Progress> progress)throws Exception{
        cancellation.check();Path partial=destination.resolveSibling(destination.getFileName()+".part");
        try(var http=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()){
            HttpResponse<java.io.InputStream> response=null;
            for(int redirect=0;redirect<=5;redirect++){
                uri=publicHttps(uri.toString());cancellation.check();
                var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).header("User-Agent","Shed/2.0 (Markdown video preview)").GET().build();
                var future=http.sendAsync(request,HttpResponse.BodyHandlers.ofInputStream());cancellation.own(()->future.cancel(true));
                response=future.get(25,TimeUnit.SECONDS);var body=response.body();cancellation.own(body);
                int status=response.statusCode();
                if(status>=300&&status<400){try(body){String location=response.headers().firstValue("Location").orElseThrow(()->new IOException("Video redirect has no destination"));uri=uri.resolve(location);}continue;}
                if(status<200||status>=300){body.close();throw new IOException("Download returned HTTP "+status);}
                break;
            }
            if(response==null||response.statusCode()<200||response.statusCode()>=300)throw new IOException("Too many media redirects");
            try(var body=response.body()){
            long total=response.headers().firstValueAsLong("Content-Length").orElse(-1);if(total>maximum)throw new IOException("Media exceeds its download limit");
            String type=response.headers().firstValue("Content-Type").orElse("").toLowerCase(java.util.Locale.ROOT);
            if(!archive&&!type.isBlank()&&!type.startsWith("video/")&&!type.startsWith("application/octet-stream"))throw new IOException("The address did not return a video");
            var deadline=DEADLINES.schedule(()->{try{body.close();}catch(IOException ignored){}},90,TimeUnit.SECONDS);
            long read=0,last=0;
            try(var output=Files.newOutputStream(partial,StandardOpenOption.CREATE_NEW)){
                byte[] buffer=new byte[65536];int count;progress.accept(new Progress(stage,0,total));
                while((count=body.read(buffer))>=0){cancellation.check();read+=count;if(read>maximum)throw new IOException("Media exceeds its download limit");output.write(buffer,0,count);long now=System.nanoTime();if(now-last>100_000_000L){progress.accept(new Progress(stage,read,total));last=now;}}
            }finally{deadline.cancel(false);}
            cancellation.check();if(read==0||total>=0&&read!=total)throw new IOException("Video download was incomplete");
            Files.move(partial,destination,StandardCopyOption.REPLACE_EXISTING);progress.accept(new Progress(stage,read,total));return destination;
            }
        }finally{Files.deleteIfExists(partial);}
    }
}
