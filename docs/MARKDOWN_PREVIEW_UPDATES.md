# Markdown preview follow-up

## Behavior

- **Image settings** opens Settings filtered to `markdown.preview.remote.images`. It does not enable network access.
- **Explorer ignored entries** use Git's ignore rules, including nested repositories, `.git/info/exclude` and global exclusions. Checks cover the loaded directory listings, run in the background in batches, and are cached for painting. Tracked files matching ignore patterns stay normal. Selected entries and change markers retain their existing contrast/colors. Git unavailable/errors leave entries undimmed.
- **Mermaid** has inline zoom in/out, Fit, actual size and a percentage indicator. Enlarged diagrams have horizontal/vertical scrollbars; Ctrl+wheel changes zoom. Zoom is bounded from 10% to 800%; Fit can shrink further when needed. These controls operate on the cached raster, so extreme enlargement can soften edges.
- **Math uses actual MathJax 4.1.3**, packaged with SVG path fonts and evaluated by the existing GraalJS runtime. Batik rasterizes the SVG. No browser, Node process, CDN scripts or remote font downloads are needed at runtime. See [bundle provenance and rebuild instructions](../assets/mathjax/README.md).
- Supported math delimiters: `$...$`, `\(...\)`, `$$...$$`, `\[...\]` and GitHub-style fenced `math` blocks. Code fences and inline backtick spans are preserved, including longer fences containing shorter examples. Indented code is left literal; currency followed by a digit is not treated as a closing math delimiter.
- Large documents (over 16,384 UTF-16 units) and documents with math/media run through a bounded background worker. One pending request is retained; newer revisions supersede queued work. Prepared HTML is installed only for the current revision. Closing a preview retires its cache after active work finishes. Short ordinary Markdown retains its immediate path.
- Code/table blocks are serialized from their own subtree and prepared before attaching the preview. Embedded CSS inherits the parent's defaults once, avoiding duplicated style lookup paths. Live block updates still use the existing coalesced update path.

## Markdown compatibility

The parser is CommonMark with the formal [GFM extensions](https://github.github.com/gfm/): tables, task lists, strikethrough and extended autolinks. GitHub-style alerts, footnotes and heading anchors are also enabled. Alert kind is retained and rendered with a distinct border using a single CSS class that Swing can match.

This is not a browser implementing every GitHub website feature. Raw HTML uses Shed's existing stricter sanitization and resource policy: scripts, iframes, event handlers and arbitrary styling remain unavailable. Videos remain explicit external links. Normal previews load bounded remote HTTPS images by default after a person opens the preview; setting `markdown.preview.remote.images` to `false` disables them. Offline audit fixtures and agent-opened previews keep remote requests disabled. Relative/local images retain their existing policy. GFM itself does not specify math, Mermaid, footnotes or alerts; those are separately supported extensions.

The bundled MathJax TeX packages are base, AMS, newcommand, configmacros, textmacros, boldsymbol, cancel, mathtools, mhchem, braket, physics and color. Matrices, aligned equations, fractions, chemistry and cancellation are qualified by engine/raster tests. Macros are local to each expression. Dynamic package loading, arbitrary HTML, external links/images and complete LaTeX documents are unavailable; unsupported math remains source text. MathJax's own scope is described in its [TeX differences](https://docs.mathjax.org/en/latest/input/tex/differences.html). Offline direct linking follows the [official module approach](https://docs.mathjax.org/en/v4.1/server/direct.html).

## Reproducing the offscreen benchmark

After `make build`:

```sh
python3 scripts/benchmark-markdown-preview.py \
  --jdk "$(scripts/resolve-toolchain.sh home)" \
  --jar target/shed-2.0.0.jar \
  --output target/markdown-preview-speed
```

Optional: add `--baseline-jar /path/to/preserved-before.jar` for a second JVM run using the earlier synchronous installation path. Use a new output directory each time.

The fixed probe renders prose, code and table documents at 16, 64, 256 and 1024 KiB, three samples each. It reports Markdown conversion, detached document/block preparation, EDT installation, and initial plus final-page layout/paint separately. It checks the trailing marker to reject truncated documents. The JVM is headless, heap is bounded to 512 MiB, and application home/temp directories are disposable. No native window or remote resource is opened. Three samples are diagnostic medians/maxima, not statistically strong tail-latency estimates. Font environment, host contention, JVM warmup and layout complexity affect the results.

## Measured limits (2026-11-29)

The final packaged-JAR run completed all 36 samples and verified every trailing marker. Raw timings and artifact hashes: `target/markdown-preview-speed-final/report.json` and `current.jsonl`. The preserved baseline/intermediate run is `target/markdown-preview-speed-qualified/report.json`. Host load exceeded available CPUs during qualification, so these measurements are diagnostic, not a stable latency guarantee.

| Fixture | UTF-16 units | Conversion median (ms) | Background preparation median (ms) | EDT install median (ms) | Top/bottom layout + paint median (ms) |
| --- | ---: | ---: | ---: | ---: | ---: |
| code | 260983 | 11.0 | 206.1 | 593.3 | 68.7 |
| code | 1047714 | 31.3 | 621.6 | 1738.4 | 311.5 |
| prose | 262100 | 108.8 | 143.9 | 115.7 | 596.5 |
| prose | 1048598 | 265.1 | 383.2 | 495.0 | 2869.2 |
| table | 261348 | 114.7 | 607.8 | 1930.5 | 287.1 |
| table | 1047532 | 316.6 | 1764.4 | 7441.0 | 1528.6 |

**Remaining performance gap:** large Swing documents still incur substantial view installation/layout time, especially dense tables. The conversion and generated-media path now runs off the EDT, queued stale work is coalesced, and block serialization avoids repeated whole-document traversal, but this does not establish smooth interaction for arbitrary megabyte-scale previews. A virtualized/paged view would be a separate architectural change; this patch retains complete document text, selection, links and existing scroll behavior. No rendering benchmark was truncated or excluded to conceal the slow cases.

## Verification

- `make build` passed; the packaged JAR includes the actual MathJax engine and license. Rebuilding the vendored bundle reproduced SHA-256 `5aad5cdb7f1b90d602d92dbf6e9e0a10072f1f19bdd42ccc7fca1428fa1aaba1`.
- Focused rendering qualification: 30 tests passed before the additional long-document scrolling case. The final suite also passed that case, all three async lifecycle/revision tests, both diagram tests, all four GFM tests, engine/raster tests and existing preview regression tests.
- Full source-reviewed headless run with `--audit-markdown`: **759 tests: 752 passed, six optional checks skipped, one existing error**. `AgentChangeTourTest.chunkInsertionHasNoThinTrackingCaretAndRetainsTheExactSource` still reports an out-of-bounds screenshot coordinate, previously recorded in `MARKDOWN_PREVIEW_AUDIT.md`; it was not changed or suppressed. The preview scroll-capture audit passed and regenerated all eight width/font/theme scenarios under `target/markdown-preview-audit/`.
- A disposable real-Git fixture passed 157 ignored-entry checks, including tracked exceptions, nested repositories, Unicode paths, batch boundaries, info and global exclusions. The committed `ExplorerIgnoreProbe` provides a read-only integration probe for reproducing these checks.
- Raw runner evidence is copied into `target/markdown-preview-followup-evidence/`. Benchmark reports retain raw samples, commands and JAR/probe hashes. `git diff --check` passed.
- No native desktop windows, browser automation, live HTTPS image downloads or compositor/fractional-scale tests were run. Mermaid zoom uses cached raster images; extreme enlargement may soften edges. The formal extensions and fixtures above are qualified, not every third-party Markdown dialect or arbitrary MathJax package.

## Live remote-image verification

The disabled badges in the offline scroll-capture audit reflect its explicit `() -> false` fixture, not the normal application's default. On 2026-11-29 the separate live packaged-JAR check downloaded, decoded and painted all three real README badges: two Shields SVGs (108×20 each) and the GitHub Actions SVG (183×20). It waits for Swing's image views to load before capturing. The report and actual rendered capture are in `target/remote-image-smoke-qualified/`.

Run the explicit network check without opening a desktop window:

```sh
python3 scripts/test-remote-markdown.py \
  --jdk "$(scripts/resolve-toolchain.sh home)" \
  --output target/remote-images-live
```

The output directory must be new. This uses the packaged JAR and disposable home/cache directories; the ordinary offline test suite still makes no remote-image requests.
