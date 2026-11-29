# README rendering against the supplied GitHub reference

The previous live badge smoke checked successful downloads and decoding, then captured a synthetic strip too early in Swing's image layout. It missed the visible overlap. This change uses the actual README and native `MarkdownPreviewPane`, waits for downloads and reflow, captures the full document, and checks image geometry as well as decoding.

## Changes

- Responsive images notify the parent when their measured dimensions change. Painting is bounded to the assigned rectangle and preserves aspect ratio. Inline images expose a line-break opportunity so badge rows can wrap. The regression fixture covers adjacent linked badges, asynchronous loading, wide/narrow resizing, non-overlap and image ink containment.
- Markdown soft line breaks render as whitespace. Whitespace between adjacent image links is retained explicitly because Swing otherwise drops it. Normal word-break opportunities take priority over the long-token fallback, avoiding premature breaks before inline code.
- The reading font is larger than the surrounding UI font (16 at a 13-point UI baseline) and follows UI size changes. Headings use GitHub-like sizes, weight and major-section dividers. Heading code retains the heading's typeface/size and its inline-code background.
- Paragraph/list spacing and indentation follow the supplied reference more closely. Inline code and fenced code use separate themed surfaces; nested code matches its enclosing panel. Links and alert labels use distinct readable accents, and callouts retain their colored border.
- Code blocks have a copy icon that copies their document text. It does not alter source or selection. The icon is painted and inspected in offscreen captures; native clipboard transfer is not exercised by the headless suite.
- Videos have a framed media card with an explicit external-playback link. This Swing renderer still does not embed a video decoder/player or download video files/posters. This remains a material difference from GitHub's video widget; there is no claim of full browser pixel parity.

## Verification

The failing image-layout reproduction is `/tmp/shed-badge-overlap-repro.json`. The original fixture failed because allocated width could be smaller than the image's painted size. It was extended to check actual pixel containment and natural badge widths on a wide viewport while allowing aspect-preserving compression on narrow viewports. The existing horizontal-overflow, code visibility, interaction, source-preservation and theme tests remain enabled.

The expanded live check is reproducible with:

```sh
make build
python3 scripts/test-remote-markdown.py \
  --jdk "$(scripts/resolve-toolchain.sh home)" \
  --output target/readme-github-live
```

Use a new output directory. The fixed probe opens the real README through the production pane with remote loading enabled. It validates all four remote images (three badges and the installation screenshot), the local logo, badge allocations, absence of page-wide horizontal overflow, and the final README section. It uses Shed's font-rendering hints and captures each scroll position without opening any desktop window. The first capture is `loaded.png`; successive captures are `page-N.png`.

The broad source-reviewed run before the final spacing adjustment completed **762 tests: 755 passed, six optional skips and the previously documented unrelated `AgentChangeTourTest.chunkInsertionHasNoThinTrackingCaretAndRetainsTheExactSource` screenshot-coordinate error**. No existing test was disabled. The old inline/fenced-code background equality assertion was updated to require the fenced code's background to match its panel, since the supplied GitHub reference uses different inline and block surfaces; contrast checks remain in place.

## Final qualification

- `make build` passed. The final live check against that JAR passed all four real HTTPS images, the local logo, non-overlapping badges with retained separator whitespace, no page-wide overflow and the final README section. All five scroll captures were visually inspected, including the title/badges, callout/media card, installation image, code panels and final installers.
- Actual captures and JAR/probe/README hashes: `target/readme-reference-release/report.json`, `loaded.png`, and `page-0.png` through `page-4.png`. The images come from the production `MarkdownPreviewPane`, not a synthetic badge-only document.
- Final source-reviewed headless run with the eight-scenario offline scroll audit: **764 tests: 757 passed, six optional skips, one pre-existing screenshot-coordinate error** in `AgentChangeTourTest.chunkInsertionHasNoThinTrackingCaretAndRetainsTheExactSource`. No new failures remain in the tested preview flows. Raw results are copied to `target/readme-reference-evidence/`.
- The new geometry test checks natural widths and separator spacing on a wide viewport, wrapping under narrower widths, rectangle non-overlap and that actual image pixels remain inside their allocations. Style tests check heading code/dividers, list indentation, inline-code paragraph flow and callout colors. Existing interaction, source immutability and code-contrast tests remain enabled.
- No desktop window or browser was opened. Native clipboard transfer, embedded video playback and compositor-specific rendering are outside this headless verification. The video card opens its media externally; code syntax highlighting and GitHub's complete browser behavior are not claimed by this layout correction.

## Native video follow-up

The external-only card limitation above is superseded by the lazy in-app player. See [video playback and motion qualification](MARKDOWN_VIDEO_AND_MOTION.md). The safe external link remains as a fallback; no video is loaded until Play.
