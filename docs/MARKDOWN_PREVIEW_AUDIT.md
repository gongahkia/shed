# Markdown preview audit

Scope: the repository README, inspected from top to bottom in the real Swing preview at 560 × 740 and 900 × 740 logical pixels, plus the supplied live desktop screenshot. Eight offscreen captures cover the complete document. Remote images were deliberately disabled during capture; no desktop window or browser was opened. This is a scoped visual audit, not a claim that every Markdown feature or platform has been qualified.

## Findings to fix later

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

Fix the P1 items first. Explicit supported colors and heading inheritance should precede spacing polish; image sizing and list continuity affect layout/content correctness. Keep Markdown production rendering unchanged until these fixes are implemented and reviewed separately.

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

Unqualified: the native compositor/fractional scale, remote-image loading, dark themes, tables, math, Mermaid, very large documents, interactive anchors/links, keyboard navigation and source/preview scroll synchronization. The screenshots alone cannot establish those behaviors.
