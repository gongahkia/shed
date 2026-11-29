package shed;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.function.Consumer;

interface VideoBackend extends AutoCloseable {
    record Media(Path file,VideoRuntime.Tools tools,double duration,int width,int height,boolean audio) {
        public Media {if(!Double.isFinite(duration)||duration<=0||duration>86400||width<1||height<1||(long)width*height>16_777_216)throw new IllegalArgumentException("Video exceeds playback limits");}
    }
    record Frame(BufferedImage image,double position) { }
    Media prepare(String source,File document,boolean remoteAllowed,VideoCancellation cancellation,Consumer<VideoDownload.Progress> progress)throws Exception;
    void video(Media media,double start,boolean continuous,VideoCancellation cancellation,Consumer<Frame> frames)throws Exception;
    void audio(Media media,double start,VideoCancellation cancellation,Consumer<byte[]> samples)throws Exception;
    @Override void close();
}
