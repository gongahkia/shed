# Lazy video runtime

Shed uses an installed `ffmpeg` and `ffprobe` when both are available. Otherwise the first explicit video play installs the current platform's **FFmpeg 8.1.2 / JavaCPP Presets 1.5.14** runtime from Maven Central. The main JAR contains only this manifest and notices, not native binaries. Supported artifact platforms: Linux x86-64/arm64, macOS x86-64/arm64, Windows x86-64.

`manifest.json` pins the full HTTPS URL, compressed byte size and SHA-256 of each original release artifact. Archives are verified before bounded extraction into `~/.shed/cache/video-runtime/`; installation is locked across app instances. Cancellation leaves no completion marker. License notices are copied alongside the cached tools. No executable is downloaded merely by opening a Markdown document.

The qualified Linux artifact reports GNU LGPL version 3 or later. The accompanying LGPLv3 and GPLv3 texts come from the matching FFmpeg release. Upstream runtime distributions include other separately licensed components; consult upstream build configuration and source for their notices.

Corresponding sources/build recipes:

- https://github.com/bytedeco/javacpp-presets/tree/1.5.14/ffmpeg
- https://github.com/FFmpeg/FFmpeg/tree/n8.1.2
- https://ffmpeg.org/releases/ffmpeg-8.1.2.tar.xz
- https://repo.maven.apache.org/maven2/org/bytedeco/ffmpeg/8.1.2-1.5.14/

The standalone programs are invoked without a shell, against a local bounded media file. Network protocols, playlist demuxers and automatic autoplay are disabled. Remote media download is a separate validated HTTPS operation with bounded redirects, size, deadline, actual-byte progress and cancellation.
