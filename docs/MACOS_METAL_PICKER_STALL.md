# macOS Metal rendering stall

On macOS with JDK 21 (checked on 21.0.12), Java 2D's default Metal pipeline can
stop a window from drawing:

- `make demo-workbench` stalled every time a modal picker (Find File, Open
  Buffers) opened. A thread dump showed the AppKit thread inside
  `MTLLayer.blitTexture` while holding the AWT lock, and Swing's event thread
  waiting for that lock. No Shed code was on either stack.
- On 9 December 2026 the Crash Recovery dialog opened blank and stayed blank
  while the event thread was idle.

`MTLLayer.drawInMTLContext` takes the AWT lock on the AppKit thread and then
waits in `[CAMetalLayer nextDrawable]`, which blocks when the window server
stops handing out drawables. No matching JDK bug is fixed in 21u; related
reports are JDK-8318125 (CVDisplayLink threads) and JDK-8312198 (rendering
stops after display sleep, fixed in 25 only).

## What Shed does

Shed draws with the OpenGL pipeline on macOS (`-Dsun.java2d.metal=false`):

- `Texteditor.main` sets it before any AWT use (`MacRenderingPipeline`), so
  `java -jar` is covered.
- `scripts/shed`, the packaged app (`scripts/package-macos.sh`) and the desktop
  demo harnesses (`scripts/test-agent-desktop.py`,
  `scripts/test-agent-delegation.py`) pass it on the command line.

Set `SHED_JAVA2D_PIPELINE=metal`, or pass `-Dsun.java2d.metal=true`, to use
Metal again. An explicit `-Dsun.java2d.metal` always wins. Other platforms are
unchanged.

OpenGL is deprecated on macOS but still ships and was Java's default there
before JDK 17. Revisit this once Shed moves to a JDK with a Metal fix.

## Verified locally

- With a plain `java -jar` and no flags, Shed loaded the OpenGL pipeline
  (`sun.java2d.opengl.CGL*` classes, `sun.java2d.metal=false`), and the
  Crash Recovery dialog drew normally.
- With Metal forced, the same dialog stayed blank.
- With OpenGL, the full `make demo-workbench` tour passed: Find, the pickers,
  Markdown preview, search, file changes, completion, Git and Settings.
- `MacRenderingPipelineTest` covers the choice.
