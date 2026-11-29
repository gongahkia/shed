# In-app video and purposeful motion

The Markdown preview has a native video player for safe `<video src="…">` markup and nested `<source>` elements. Opening a document creates the player immediately but starts no video download or decoder. **Load video** begins preparation; the player shows actual downloaded bytes, total and percentage when the server provides a length. Unknown lengths remain indeterminate. Runtime preparation and media loading have separate labels. It never autoplays merely because a document was opened.

Pause, resume, seek, replay, mute, cancellation and **Open externally** are available in the player. A paused seek decodes one frame. Escape cancels loading or pauses playback. Starting another player cancels/pauses the previous player in that preview. Hidden/scrolled-away players pause; unchanged media survives ordinary Markdown edits. Removing media or closing its preview cancels work and releases decoder processes and session files. Generation checks discard obsolete progress and frames after a seek, cancellation or retry.

## Runtime and limits

Shed uses installed `ffmpeg` and `ffprobe` when both are available. Otherwise the first Play lazily downloads a SHA-256-pinned JavaCPP FFmpeg runtime for the platform. The standalone programs and notices are cached under `~/.shed/cache/video-runtime/`; no JNI, browser or new global installation is required. See [runtime provenance and licensing](../assets/video-runtime/README.md). An unsupported platform or download/codec failure stays visible in the player; external playback remains available.

Remote video follows the preview's existing remote-media permission (`markdown.preview.remote.images`). Agent-opened/local-only previews do not acquire permission through Play. Downloads require public HTTPS, validate redirects, have deadlines, and are limited to 256 MiB. Only completed local files reach the decoder; decoder network protocols and playlist formats are disabled. Runtime archives have a separate 40 MiB compressed/350 MiB extracted limit and verified hashes.

Playback supports the common FFmpeg MP4/MOV, WebM/Matroska, AVI and MPEG containers rather than every playlist/stream protocol. Duration is limited to 24 hours and source images to 16 megapixels. Preview output is capped at 1280×720 and 30 fps, preserving aspect ratio, to bound CPU and Swing paint work. This is an in-app preview, not a full-resolution media editor. Remote files finish loading before decoding starts; there is no range-based streaming or partial-download playback yet.

Audio decodes to stereo PCM and uses Java Sound. A missing audio device leaves video usable and reports audio unavailable. Muted source markup is respected. The README recording itself has no audio track.

## Applying the supplied UI principles

- Controls and keyboard actions take effect immediately. The player adds no decorative entrance, exit, scaling or button animation. A stable media area is reserved before loading to limit layout jumps.
- Network access, runtime installation, probing, video decoding, audio and cleanup run outside Swing's event dispatch thread (EDT). Decoder frames and progress coalesce into one pending UI update; painting uses the current frame rather than accumulating a queue.
- Cancel, pause and seek replace current work immediately; stale callbacks cannot replace newer state. Downloads are cancellable, and loading/decoding stops when its preview is hidden or disposed.
- Existing short ease-out cursor motion remains interruptible. Terminal cursor animation now repaints its dirty rectangle instead of the whole terminal on every tick.
- **Settings → Interface → Reduce motion** (`ui.reduce.motion`) shares the same policy across source/terminal carets, smooth scrolling and agent presentations. Existing reduced-motion launch flags remain supported. State text and immediate actions remain available. Media playback itself remains an explicit user action.
- The first tooltip waits 450 ms; moving to another tooltip within 750 ms shows the next immediately. Dismissal remains bounded.

The screenshot's browser-specific GPU transforms, CSS springs and drag velocity rules are not direct Swing APIs. No new drag gesture or animation system was introduced. The advice against keyboard animation also conflicts with the previously requested Vim/Emacs cursor motion; that accepted default is retained, with Reduce motion as an opt-out. Agent task animations retain their accepted timing because they communicate task activity rather than delay a UI response.

## Reproduce qualification

Build with `make build`, then run the explicit native/media check using the original README recording:

```sh
python3 scripts/test-video-preview.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --video /absolute/path/to/readme.mov \
  --output target/video-qualification-new
```

The README recording is the public GitHub attachment in `README.md`. The script compiles its probe against the packaged JAR, uses a disposable home/temp environment, downloads the pinned runtime, decodes the original recording, exercises native Markdown player controls and live HTTPS loading, and captures the player offscreen. It creates no desktop window and opens no audio device; AAC decoding is checked against generated PCM instead. This is an explicit native qualification, separate from the reviewed non-native JUnit gate.

The portable suite uses fake media backends only. It checks lazy creation, progress, cancel/retry, stale-frame rejection, pause/seek/replay, player retention/removal, archive extraction boundaries and the shared motion policy. None of those ordinary tests downloads or executes a decoder.

## Qualification results

- `make build` and `git diff --check` passed.
- Final full source-reviewed suite with the offscreen Markdown audit: **777 tests: 770 passed, six optional measurements skipped, one pre-existing error** in `AgentChangeTourTest.chunkInsertionHasNoThinTrackingCaretAndRetainsTheExactSource` (screenshot coordinate outside the capture). That existing test was not changed or disabled.
- Final focused source-reviewed suite: **79 tests passed**, including the media state machine, native component binding and reduced-motion settings.
- The explicit packaged-JAR native run passed runtime download/integrity/extraction, decoding the original 58,186,585-byte 2880×1750 H.264 recording, pause/resume, a paused seek to 20 seconds, cancel/retry during real HTTPS loading, source immutability and cleanup with zero active decoders. AAC decoded to **192,512 PCM bytes** without opening an audio device.
- During live loading/playback, **241 EDT pings measured 2.614 ms p95 and 12.482 ms maximum** on this Linux host. These are event-queue responsiveness measurements, not compositor or physical display frame timings. The preview viewport remained at `(0,0)` before loading, during loading and during playback. Initial/loading/playing captures were inspected offscreen.
- The complete README live-image/scroll smoke also passed all four HTTPS images, the local logo and final section with the new lazy player present; captures are in `target/video-readme-release/`.
- Native evidence and captures: `target/video-preview-final-capture/report.json`, `initial-player.png`, `loading-progress.png`, `native-preview.png`, `decoded-frame.png` and `player.png`.
- No desktop window, browser or physical audio device was used. The pinned Linux x86-64 runtime was executed; macOS, Windows and ARM artifacts were hash-verified but not executed on this machine. Those platform playback paths remain unverified.

Packaged JAR SHA-256: `114155a5c9206e83c727c84c00a4d1422cdf87676b37b644f80998b64b6777a7`.

## Animation-test fixture correction

The earlier screenshot-coordinate error is resolved. The fixture used a fixed 240-pixel image, but this Linux host's 16-point logical Monospaced font has 22-pixel line spacing. Its midpoint caret probe landed at row 240, outside the capture. The component now reserves its preferred document height and the image helper captures its actual dimensions. The same no-tracking-caret pixel assertion, source immutability and undo checks run at both 16 and 24 points, with an explicit assertion that the probe is in bounds. No production animation code changed.

The focused `AgentChangeTourTest` run passed all 14 tests. The complete reviewed headless suite with `--audit-markdown` now passes: **777 tests, 771 passed, six optional measurements skipped, zero failures or errors**. Evidence: `/tmp/shed-tour-fixed-focused.json` and `/tmp/shed-tour-fixed-suite.json`. No desktop window was opened.
