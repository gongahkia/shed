package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** File/manifest checks only: never executes a runtime or contacts a server. */
class VideoRuntimeTest {
    @TempDir Path temporary;
    @Test void supportedArchitecturesMapToPinnedArtifactsAndUnknownOnesFail()throws Exception{
        assertEquals("linux-x86_64",VideoRuntime.platform("Linux","amd64"));assertEquals("macosx-arm64",VideoRuntime.platform("Mac OS X","aarch64"));assertEquals("windows-x86_64",VideoRuntime.platform("Windows 11","amd64"));
        assertThrows(IOException.class,()->VideoRuntime.platform("Linux","mips"));assertThrows(IOException.class,()->VideoRuntime.platform("Windows","arm64"));
        try(var input=VideoRuntime.class.getResourceAsStream("/assets/video-runtime/manifest.json")){
            var manifest=MiniJson.asObject(MiniJson.parseStrict(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));assertEquals(5,manifest.size());
            for(var raw:manifest.values()){var entry=MiniJson.asObject(raw);assertTrue(((String)entry.get("sha256")).matches("[a-f0-9]{64}"));assertTrue(((String)entry.get("url")).startsWith("https://repo.maven.apache.org/maven2/org/bytedeco/ffmpeg/8.1.2-1.5.14/"));}
        }
    }
    @Test void extractionNeverWritesTraversalAndCancellationStopsBeforeWriting()throws Exception{
        var zip=temporary.resolve("traversal.zip");try(var output=new ZipOutputStream(Files.newOutputStream(zip))){output.putNextEntry(new ZipEntry("org/bytedeco/ffmpeg/linux-x86_64/../../escape"));output.write(1);output.closeEntry();}
        Path directory=Files.createDirectory(temporary.resolve("cache"));assertThrows(IOException.class,()->VideoRuntime.extract(zip,directory,"linux-x86_64",new VideoCancellation()));assertFalse(Files.exists(temporary.resolve("escape")));
        try(var paths=Files.list(directory)){assertEquals(0,paths.count());}
        var cancelled=new VideoCancellation();cancelled.close();assertThrows(java.util.concurrent.CancellationException.class,()->VideoRuntime.extract(zip,directory,"linux-x86_64",cancelled));
    }
    @Test void downloadPolicyRejectsLocalAndUnsafeUrlsBeforeResolvingDns(){
        for(String uri:new String[]{"http://example.com/video.mp4","https://localhost/video","https://127.0.0.1/video","https://example.com:444/video","https://user:pass@example.com/video","file:///etc/passwd"})assertThrows(IOException.class,()->VideoDownload.publicHttps(uri));
    }
}
