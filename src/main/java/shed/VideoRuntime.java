package shed;

import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/** Uses installed tools, or lazily installs the pinned desktop runtime on the first play request. */
final class VideoRuntime {
    record Tools(Path ffmpeg,Path ffprobe) { }
    private static final String VERSION="8.1.2-1.5.14";
    private static final Object LOCK=new Object();
    static String platform(String os,String arch)throws IOException{
        String cpu=switch(arch.toLowerCase(Locale.ROOT)){case "amd64","x86_64"->"x86_64";case "aarch64","arm64"->"arm64";default->throw new IOException("Video playback is unavailable on this processor");};
        String system=os.toLowerCase(Locale.ROOT);String name=system.contains("win")?"windows":system.contains("mac")?"macosx":system.contains("linux")?"linux":"";
        if(name.isEmpty()||name.equals("windows")&&!cpu.equals("x86_64"))throw new IOException("Video playback is unavailable on this platform");return name+"-"+cpu;
    }
    static Tools resolve(VideoCancellation cancellation,Consumer<VideoDownload.Progress> progress)throws Exception{
        Path ffmpeg=installed("ffmpeg"),ffprobe=installed("ffprobe");if(ffmpeg!=null&&ffprobe!=null)return new Tools(ffmpeg,ffprobe);
        return install(Path.of(System.getProperty("user.home"),".shed","cache","video-runtime"),platform(System.getProperty("os.name"),System.getProperty("os.arch")),cancellation,progress);
    }
    private static Path installed(String tool){
        String executable=tool+(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?".exe":"");
        for(String directory:System.getenv().getOrDefault("PATH","").split(java.io.File.pathSeparator))if(!directory.isBlank()){
            Path path=Path.of(directory).resolve(executable).toAbsolutePath();if(Files.isRegularFile(path)&&Files.isExecutable(path))return path;
        }return null;
    }
    static Tools install(Path base,String platform,VideoCancellation cancellation,Consumer<VideoDownload.Progress> progress)throws Exception{
        synchronized(LOCK){
            cancellation.check();String ext=platform.startsWith("windows")?".exe":"";Path cache=base.resolve(VERSION+"-"+platform);
            if(Files.isSymbolicLink(base)||Files.isSymbolicLink(cache))throw new IOException("Video cache must be a regular directory");Files.createDirectories(cache);
            Path lockPath=cache.resolve(".install.lock");if(Files.isSymbolicLink(lockPath))throw new IOException("Video cache contains a symbolic link");
            try(var channel=java.nio.channels.FileChannel.open(lockPath,StandardOpenOption.CREATE,StandardOpenOption.WRITE)){
            cancellation.own(channel);try(var lock=channel.lock()){
            cancellation.check();Map<String,Object> entry;
            try(var input=VideoRuntime.class.getResourceAsStream("/assets/video-runtime/manifest.json")){
                if(input==null)throw new IOException("Video runtime manifest is missing");entry=MiniJson.asObject(MiniJson.asObject(MiniJson.parseStrict(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8))).get(platform));
            }
            if(entry==null)throw new IOException("Video playback is unavailable on this platform");String hash=(String)entry.get("sha256");
            Path stamp=cache.resolve(".complete"),ffmpeg=cache.resolve("ffmpeg"+ext),ffprobe=cache.resolve("ffprobe"+ext);
            if(Files.isRegularFile(stamp,LinkOption.NOFOLLOW_LINKS)&&Files.readString(stamp).equals(hash)&&Files.isRegularFile(ffmpeg,LinkOption.NOFOLLOW_LINKS)&&Files.isRegularFile(ffprobe,LinkOption.NOFOLLOW_LINKS))return new Tools(ffmpeg,ffprobe);
            Path archive=cache.resolve("runtime.jar");
            if(!Files.isRegularFile(archive,LinkOption.NOFOLLOW_LINKS)||!sha256(archive).equals(hash)){
                Files.deleteIfExists(archive);VideoDownload.fetch(java.net.URI.create((String)entry.get("url")),archive,40L*1024*1024,"Preparing video player",true,cancellation,progress);
            }
            if(!sha256(archive).equals(hash)){Files.deleteIfExists(archive);throw new IOException("Video player download failed its integrity check");}
            if(Files.isSymbolicLink(stamp))throw new IOException("Video cache contains a symbolic link");
            Files.deleteIfExists(stamp);progress.accept(new VideoDownload.Progress("Preparing video player",0,-1));
            extract(archive,cache,platform,cancellation);
            for(String license:List.of("LICENSE-LGPL-3.0.txt","LICENSE-GPL-3.0.txt","README.md"))try(var resource=VideoRuntime.class.getResourceAsStream("/assets/video-runtime/"+license)){if(resource!=null)Files.copy(resource,cache.resolve(license),StandardCopyOption.REPLACE_EXISTING);}
            Files.writeString(stamp,hash);return new Tools(ffmpeg,ffprobe);
            }}
        }
    }
    static String sha256(Path file)throws Exception{var digest=MessageDigest.getInstance("SHA-256");try(var input=Files.newInputStream(file)){byte[] bytes=new byte[65536];int count;while((count=input.read(bytes))>=0)digest.update(bytes,0,count);}return HexFormat.of().formatHex(digest.digest());}
    static void extract(Path archive,Path directory,String platform,VideoCancellation cancellation)throws IOException{
        String prefix="org/bytedeco/ffmpeg/"+platform+"/";long total=0;int count=0;
        try(var zip=new ZipFile(archive.toFile())){
            var entries=zip.entries();while(entries.hasMoreElements()){
                cancellation.check();var entry=entries.nextElement();if(entry.isDirectory())continue;String name=entry.getName(),leaf;
                if(name.startsWith(prefix)){leaf=name.substring(prefix.length());if(leaf.contains("/")||leaf.contains("\\")||leaf.equals("..")||leaf.isBlank())continue;}
                else if(name.startsWith("META-INF/")&&(name.toLowerCase(Locale.ROOT).contains("license")||name.toLowerCase(Locale.ROOT).contains("notice")))leaf=name.replace('/','_');else continue;
                if(++count>256)throw new IOException("Video runtime has too many entries");Path output=directory.resolve(leaf);if(Files.isSymbolicLink(output))throw new IOException("Video cache contains a symbolic link");
                try(var input=zip.getInputStream(entry);var target=Files.newOutputStream(output)){byte[] bytes=new byte[65536];int length;while((length=input.read(bytes))>=0){cancellation.check();total+=length;if(total>350L*1024*1024)throw new IOException("Video runtime exceeds its extraction limit");target.write(bytes,0,length);}}
                if(!platform.startsWith("windows"))Files.setPosixFilePermissions(output,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
            }
        }
        String ext=platform.startsWith("windows")?".exe":"";if(!Files.isRegularFile(directory.resolve("ffmpeg"+ext))||!Files.isRegularFile(directory.resolve("ffprobe"+ext)))throw new IOException("Video runtime is incomplete");
    }
}
