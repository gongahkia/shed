# Markdown preview audit

Status: the ten findings have targeted fixes and automated qualification described in the resolution section below. The original audit is retained for context.

Original audit scope: the repository README, inspected from top to bottom in the real Swing preview at 560 × 740 and 900 × 740 logical pixels, plus the supplied live desktop screenshot. Eight offscreen captures cover the complete document. Remote images were deliberately disabled during capture; no desktop window or browser was opened. This is a scoped visual audit, not a claim that every Markdown feature or platform has been qualified.

## Original findings

| Priority | Finding and evidence | Recommended change |
| --- | --- | --- |
| P1 | Inline code is almost unreadable on the light theme: dark text sits on black rectangles throughout Features, installation instructions and native packaging. | Give inline code explicit, contrasting foreground/background colors that Swing supports. The renderer emits eight-digit CSS hex colors; verify their interpretation before choosing replacements. |
| P1 | Code blocks have two backgrounds: a charcoal block with black patches behind individual lines. | Use an explicit inherited block foreground and the same supported background on nested code; verify actual Swing pixels rather than generated HTML alone. |
| P1 | Image percentage sizing is ineffective. The logo stays approximately the same absolute size at both capture widths, despite `width="20%"`; the live screenshot shows an even larger logo occupying most of the preview. | Resolve percentage widths against the available viewport and preserve aspect ratio. Add real layout checks at several widths and UI zoom levels. Keep image-source restrictions intact. |
| P1 | Inline code does not inherit heading size. The README title starts with a tiny `Shed` beside a large heading; the same issue affects “Video of Shed…” and “Building Shed yourself”. | Make code inherit each heading's size, weight and foreground while retaining a monospaced family. |
| P1 | Numbered instructions restart incorrectly after code fences. The Linux step numbered 3 becomes 1, and the second build step becomes 1. | Preserve and validate ordered-list start attributes. The HTML sanitizer currently allows `ol` but does not admit its `start` attribute; retain strict numeric validation when correcting this. |
| P2 | The video section is effectively empty. Its heading is followed by whitespace, with no player, poster, link or explanation. | Keep unsupported video safe, but show a useful external-video link or poster instead of silently discarding the content. The sanitizer excludes `video`. |
| P2 | The IMPORTANT note loses its callout hierarchy and resembles an ordinary paragraph headed “Important”. | Use a Swing-compatible callout container with a clear label, border, spacing and theme-aware contrast. |
| P2 | Lists and paragraphs are densely packed, particularly Features and the platform instructions. | Qualify actual baseline spacing and section/list margins in Swing. [Inference] the browser-oriented CSS line-height and spacing rules are not all reaching the intended layout. |
| P2 | Blocked/failed remote-image placeholders give little useful context, e.g. “Image unavailable:” for badges with empty alt text. | Distinguish disabled remote images from failed loads, provide a useful fallback label and expose the existing image preference. Do not silently enable remote requests. |
| P2 | The supplied live screenshot has page-wide horizontal overflow, including the badge strip; the offscreen local-only captures do not reproduce it. | Reproduce with remote images enabled and the user's actual zoom. Confine necessary horizontal scrolling to wide code/tables and bound media to the viewport. The exact trigger remains unverified. |

The table above records the original findings. The fixes and their qualification are recorded below; native platform and live-network limits remain explicit.

## Evidence and reproduction

Captures and measured viewport/view dimensions are written to `target/markdown-preview-audit/`. Files `readme-560-0.png` through `readme-560-3.png` and `readme-900-0.png` through `readme-900-3.png` cover successive scroll positions. These are offscreen evidence, not screenshots of the user's running JVM.

```sh
python3 scripts/run-portable-tests.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --maven /usr/share/java/maven \
  --repository "$HOME/.m2/repository" \
  --output /tmp/shed-markdown-audit-new.json \
  --tests MarkdownPreviewAuditTest --audit-markdown
```

The output JSON path must be new. Toolchain paths above describe this Linux checkout. The audit uses the current production MarkdownPreviewPane, MarkdownPreviewHtmlKit, renderer and local image resolver, with Swing text-rendering defaults installed. It does not substitute a browser renderer.

Original qualification gaps (superseded below where covered): the native compositor/fractional scale, remote-image loading, dark themes, tables, math, Mermaid, very large documents, interactive anchors/links, keyboard navigation and source/preview scroll synchronization. The screenshots alone cannot establish those behaviors.


## Resolution and automated qualification

All ten original findings have targeted fixes in the main Markdown preview. “Qualified” here means the real Swing document/view/layout/paint path in headless execution; it does not mean an OS-level mouse/keyboard or compositor test.

| Finding | Implemented behavior | Evidence |
| --- | --- | --- |
| Inline code contrast | Explicit opaque theme colors, with foreground/background contrast checked in light and dark themes. | MarkdownPreviewUiTest inspects actual Swing glyph styles and checks at least 4.5:1 contrast. |
| Nested code backgrounds | Block and nested code share one background and foreground. | Actual glyph assertions and regenerated code-block captures. |
| Percentage images | Image views resolve percentage width against the viewport and preserve aspect ratio. | MarkdownPreviewLayoutTest resizes the same image across 400/800/1200-pixel widths. |
| Heading code | Monospaced heading spans use the enclosing heading's explicit size and weight. | Actual heading/code glyph sizes match in both themes. |
| List continuity | The sanitizer accepts only bounded numeric ordered-list start values. | Start=3 survives into the Swing HTMLDocument; README steps remain numbered after code fences. |
| Video fallback | Safe sources become explicit Open video links without automatic media loading. | The complete render/parse path retains safe links, rejects JavaScript URLs, and leaves code samples literal. |
| Callouts | Swing-compatible single-class styling, a visible border, themed background and bold title. | The rendered view retains its 4-pixel border and bold label; light/dark README captures were inspected. |
| Dense spacing | Explicit section/paragraph/list margins and percentage line height replace ambiguous rules. | A real list-layout assertion checks baseline separation; the font-size matrix exercises 13/20/26-point text. |
| Image status | Disabled, pending, failed and request-limit states have distinct messages; empty alt text gets a host/filename fallback. An Image settings button opens existing Settings without enabling requests. | Disabled-state and settings-action checks; existing HTTPS restrictions and request limits remain. |
| Horizontal overflow | Code and tables own horizontal scroll containers, while ordinary text and badges stay within the document width. | Eight cached approved-remote badges, a long link, a wide code block and a 30-column table are exercised at 360/560/900-pixel widths and 13/20/26-point fonts. Outer overflow is checked while inner horizontal scrolling remains available. |

Three implementation regressions were caught and fixed before qualification: embedded blocks did not paint through Swing's peerless component wrapper, a scrolled block could shrink to its scroll container's minimum line height, and an inappropriate composite-view wrapper failed during incremental HTML insertion. The final leaf view handles those updates without assuming one child view per parsed paragraph; a 64-line live-update check verifies the complete embedded content. The regression now checks actual text pixels both at the top and after scrolling a block in from below the viewport. Embedded content also retains application focus/key routing and forwards hyperlink events through the preview's existing handler.

The existing parser, renderer and pane tests are included in the reviewed suite. Document structure, Unicode/code whitespace, source snapshots, source revision, undo state, listener cleanup, selection/copy text and refresh behavior remain checked. The old requirement for pixel/geometry equality with stock HTMLEditorKit was replaced because responsive images and independently scrollable blocks intentionally change that geometry; real rendered-pixel and viewport-overflow checks cover the new behavior.

### Reproduce the focused end-to-end checks

```sh
python3 scripts/run-portable-tests.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --maven /usr/share/java/maven \
  --repository "$HOME/.m2/repository" \
  --output /tmp/shed-markdown-qualification-new.json \
  --tests MarkdownPreviewRendererTest,MarkdownPreviewHtmlKitTest,MarkdownPreviewPaneTest,MarkdownPreviewUiTest,MarkdownPreviewLayoutTest,MarkdownPreviewAuditTest \
  --audit-markdown
```

The audit now captures the entire README at two widths, two font sizes and both light/dark themes (eight scenarios). Every scenario is scrolled through to its end. Current captures are regenerated under `target/markdown-preview-audit/`; old captures are removed so they cannot be mistaken for current results. Ordinary images are tested from local files and an explicitly primed approved-HTTPS cache; this avoids external network dependencies. Sample math and Mermaid generation are exercised offline by the existing renderer tests.

Remaining qualification limits: no native desktop window, browser, OS keyboard/mouse injection, live HTTPS download, or compositor/fractional-monitor test was run. These checks do not establish all Markdown syntax combinations or every specialized surface such as notebook HTML outputs. They establish the main preview flows and fixtures listed above. The source/preview scroll synchronization feature has not been comprehensively requalified by this change.

### Final results

- Main-preview qualification: **21 tests passed**, including the complete scroll-capture audit.
- Complete reviewed headless suite on the working tree: **745 tests; 738 passed, six optional measurements skipped, one existing error**. The error remains `AgentChangeTourTest.chunkInsertionHasNoThinTrackingCaretAndRetainsTheExactSource`, whose screenshot coordinate is out of bounds. It was previously reproduced before these changes and was not altered here.
- **54 captures** cover eight complete README sweeps. The generated overview is `target/markdown-preview-audit/overview.png`.
- `make build`, `git diff --check`, and changed production-class bytes in the packaged JAR passed verification.
- Raw results and the packaged-JAR SHA-256 are retained under `target/markdown-preview-qualification/`.

No further failures were found in the tested main-preview flows. The native/live-network and specialized-surface limits above remain; passing these fixtures is not an assertion that every Markdown document is flawless.

## Follow-up: image preferences, ignored entries, diagram zoom and MathJax

See [Markdown preview follow-up](MARKDOWN_PREVIEW_UPDATES.md) for implementation, benchmark results, the expanded offscreen qualification and remaining large-document layout limits. Math rendering now uses actual bundled MathJax, and the large/media preview path has background preparation. The older synchronous-renderer descriptions above describe the earlier qualification.
