# Memory retention, startup and matched input measurements

This round removes a duplicate immutable source-text backing at load time, bounds stale backing after repeated deletions, and defers managed language-service construction until it is used. The results establish a memory improvement for these large-file fixtures, not uniform startup or Sublime parity. Comparable external-input and scrolling controls now run against both editors.

## What changed

The snapshot tree previously copied every 8 KiB chunk from the decoded source string. The disk/saved baseline retained the original string as well. Tree pieces now hold immutable source-string ranges and cache their newline summaries. Rebuilding a tree path shares those pieces rather than copying text or rescanning each full piece. Historical snapshots remain immutable, and revision and UTF-16 offset semantics remain unchanged.

Sharing ranges can retain deleted source. Accumulated deletions therefore trigger a compaction when they exceed the larger of 8 KiB and half the remaining source length. A whole-document replacement directly shares the replacement string. This is a bounded stale-backing policy for a snapshot, not a bound on all historical snapshots, undo data or the Swing document. Compaction copies the remaining live source; it is an occasional linear operation rather than a constant-time edit.

Java's five logical font names now resolve directly without first enumerating installed font families. Custom-font resolution and Unicode shaping retain their existing paths. Managed language-service construction captures its configuration directory at controller creation and initializes its service once, on demand. Existing server startup, installation approvals and management actions still use the same implementation. This moves work to first use; it does not make that work free.

## Measurement boundaries

The preserved baseline is the preceding product, `a92171128`; the measured candidate is `3c23eeba3`. All builds and correctness tests finished before the serialized performance run. JAR, runner and probe hashes accompany the raw samples. Measurements use this ThinkPad, Linux x86-64 and Java 21; macOS qualification is intentionally excluded for this round. Sublime Text is the same portable build 4215 used previously.

Every GUI launch runs on private Xvfb with disposable home/configuration/source and owned-process cleanup. No personal desktop windows or configuration were changed. There is no OS-cache purge, physical-display measurement or running language-server workload. Java-server startup attempts failed in both Shed revisions; the typing reports verify zero running servers. System load is recorded per process. Alternation limits ordering bias but does not remove scheduler, JIT, GC or host-load variation. The 15,000/150,000 labels count generated newline-terminated records; Swing also reports a trailing empty line. Visual/input fixtures replace the first Java record with a marker; the internal typing fixture uses Java records throughout.

## Retained memory

The ownership diagnostic opens a real source editor on 10,050,000 ASCII characters, waits for background startup, requests GC, and inspects identity-deduplicated backing arrays. It also collects a live class histogram, JVM Native Memory Tracking and `/proc` proportional/resident memory. The instrumented process is separate from the unprofiled paired performance runs.

Combined snapshot/disk/saved string backing falls from **20,100,000 to 10,050,000 bytes**. Both versions retain a 10,574,289-character Swing gap array, 1,227 snapshot nodes, zero undo entries and just two cached foreground layouts containing 132 source characters. The foreground layout cache is not the dominant retainer in this fixture. Clearing that cache and collecting again is recorded as a diagnostic, not an exclusive retained-size attribution: other asynchronous work and GC can change heap between samples.

The histogram also exposes substantial line-position/element objects and indexed symbols. Those are remaining retainers, alongside Swing's large character array. Used heap, committed JVM categories, RSS and PSS describe different things: NMT committed memory is not resident memory, and subtracting live heap from RSS does not produce a reliable native-memory total. Font/native/JVM mappings remain relevant even after source backing is shared.

In this loaded-editor diagnostic, both histograms contain roughly 6.0 MB of gap-position metadata, 6.0 MB of leaf elements, 2.4 MB of sticky-position objects and 4.8 MB of symbol objects. These are shallow class totals, not a dominator-tree ownership calculation. The same 2,891 `TrueTypeFont` objects and 47,361 font directory entries remain. Total byte-array storage falls from 28.97 to 18.89 MB while character-array storage remains 21.25 MB, consistent with the identity-based source-backing measurement.

NMT committed Java heap is 180 → 147 MiB; total committed is about 333 → 300 MiB. GC bookkeeping remains about 57 MiB and the `Other` category about 9.8 MiB in both versions. Those figures include the diagnostic JVM/JFR setup and are single process snapshots. They do not establish equivalent reductions in live objects, native allocations or steady-state resident memory.

The listener-driven lifecycle probe exposes a material limit. For a 9,900,000-character file, current essential string backing is 9,900,000 bytes immediately after load, versus 19,800,000 before. **After one insertion and save, both retain 19,800,002 bytes**: the new saved/flat string coexists with the tree's previous backing. This round does not solve that saved-document duplication. After deleting all but ten characters and saving, current string backing is ten bytes, versus twenty before; both still retain a 10,424,289-character Swing gap array. The large deletion clears undo under the existing byte policy. Source/snapshot/saved-file contents match. This control exercises the same incremental snapshot callback as the editor, without its desktop file watcher. An initial bare-buffer probe omitted that callback and rebuilt on save; its misleading save result is retained separately and superseded.

Three alternating model JVM pairs provide fifteen load observations per revision/fixture. Retained heap is the post-GC delta, rather than process RSS or cumulative allocation. The model's nominal 1/10 size labels mean approximately 1/10 × 1,048,576 UTF-16 source units before complete-line truncation. Unicode UTF-8 files contain more encoded bytes; raw observations retain actual file sizes. These are not all equal-byte-size files.

| Model fixture | Previous/current median load ms | Previous/current retained heap MiB |
| --- | ---: | ---: |
| ASCII, nominal 1 | 65.85 / 46.87 | 6.68 / 5.68 |
| ASCII, nominal 10 | 499.78 / 563.90 | 58.48 / 48.47 |
| CRLF, nominal 10 | 490.73 / 449.02 | 68.11 / 58.26 |
| Unicode, nominal 1 | 98.57 / 111.53 | 8.63 / 6.60 |
| Unicode, nominal 10 | 955.73 / 766.20 | 77.80 / 57.67 |

Timing is mixed. ASCII nominal-10 loading and Unicode nominal-1 loading regressed. Unicode nominal-10 p95 rose from 1,809.43 to 2,511.28 ms despite its better median. The three cold deep-highlight observations per revision have median **257.78 → 420.50 ms**; warm deep median is 0.97 → 1.03 ms, with p95 4.19 → 10.51 ms. After-prefix-edit median/p95 is 0.56/13.61 → 0.87/27.24 ms. The cold control scans/reads the same 10,050,000 characters and creates the same 257 checkpoints, with roughly unchanged allocation. These results do not demonstrate a highlighting speedup; three cold samples and variable load/JIT behavior limit attribution. All samples remain included. Completion build median improves in this run while both completion p95 values worsen; its unchanged allocation is retained in the raw results.

## Startup and first use

The constructor previously initialized the managed service and distribution trust data before the window. That construction is now deferred, and standard logical-font lookup skips explicit enumeration. The final JFR profiles identify a larger remaining path: **`BundledEditorFont.Holder.load → GraphicsEnvironment.registerFont → installed-font discovery`**. Registration appears in 94 of 127 constructor-attributed baseline samples and 91 of 117 candidate samples, with no truncated constructor stacks. Those are sample counts, not CPU-time percentages. The final profiles contain no constructor samples attributed directly to `FontFamilyCatalog` or managed-service construction; stage differences alone cannot isolate their timing contribution. Instrumented constructor timings are observations, not uninstrumented startup estimates.

The final instrumented constructor-to-visible sample is **5,540.5 → 5,742.6 ms**, so it does not show an overall constructor improvement. Services fall from 401.8 to 246.4 ms, while the editor-pane stage remains 4,266.3 → 4,202.4 ms. The unprofiled paired launches below are the primary startup comparison; neither set supports a uniform startup speedup.

The actual first Language pane opens, paints, reuses the same panel on a second request and leaves source content/revision/modified state unchanged. In the final diagnostic its first painted use costs **85.33 ms before and 252.10 ms after**, including the deferred service. These are single instrumented samples. The first-use cost is explicitly retained rather than hidden behind a faster startup score.

Visual startup uses five alternating launches per variant and size through the production launcher, with class caching disabled or with a separately trained and verified warm AppCDS archive. The warm archive's shared loading of `shed.Texteditor` is checked before timing. First source glyphs are verified from captured pixels; that criterion does not verify completed syntax. The memory sample occurs about one second later, with its actual delay retained in each observation. Neither memory-at-first-glyph nor peak/steady-state memory is claimed. Five-launch p95 values are maxima, not reliable population-tail estimates.

| Java fixture / editor | Window mapped median ms | First verified glyphs median ms | PSS median MiB |
| --- | ---: | ---: | ---: |
| 15,000 lines / previous Shed | 1,979.88 | 2,635.49 | 195.35 |
| 15,000 lines / current, cache off | 1,680.15 | 2,088.65 | 192.59 |
| 15,000 lines / current, warm CDS | 1,018.15 | 1,357.16 | 182.21 |
| 15,000 lines / Sublime | 430.92 | 1,064.75 | 160.25 |
| 150,000 lines / previous Shed | 1,360.32 | 2,010.11 | 295.65 |
| 150,000 lines / current, cache off | 1,795.13 | 2,613.89 | 270.06 |
| 150,000 lines / current, warm CDS | 1,368.36 | 2,342.31 | 280.66 |
| 150,000 lines / Sublime | 566.69 | 8,045.21 | 195.83 |

Current cache-off startup improves on the smaller fixture and regresses on the larger one. Warm CDS remains useful for window mapping, but does not consistently lower sampled PSS relative to cache-off. Sublime maps its window earlier in both sizes and uses less proportional memory. Its large-file glyph-readiness score includes a different rendering/highlighting path; Shed's earlier marker does not establish an overall large-file editing win.

The unchanged internal typing control uses six alternating JVM pairs and 150 edit/completed-paint observations per revision/size, without the launcher or CDS:

| Java fixture | Previous p50 / p95 ms | Current p50 / p95 ms |
| --- | ---: | ---: |
| 15,000 lines | 3.51 / 8.24 | 3.24 / 8.00 |
| 150,000 lines | 2.16 / 6.81 | 2.14 / 6.02 |

Both current p95 values pass the unchanged 16 ms budget. These results differ from the earlier, lower-load session; compare the paired revisions within this run. Picker p95 improves on the smaller fixture (39.88 → 35.32 ms) but regresses on the larger one (20.73 → 30.03 ms). The large-file typing process RSS median falls from 332.30 to 286.79 MiB and used heap from 117.16 to 94.83 MiB; those are separately timed process observations, rather than ownership measurements or peak memory.

## Direct interaction controls

The new runner measures the same injected action in Shed and Sublime: insert `Q` at the end of a known first-line marker, then Page Down from the top of the same generated document. Unique row identifiers distinguish viewport targets. Each editor calibrates its own expected glyph and final viewport pixels; fonts, themes, grammar engines and rows per viewport can differ. Plain-text and Java fixtures at 15,000 and 150,000 lines are tested separately. These controls do not establish identical full-highlighting work.

Each qualified size/language uses three alternating launches per editor and twelve samples per operation per launch, giving 36 observations per editor/operation. Three workloads qualified, with 27 timed editor launches and 648 operation observations. The 150,000-line Java comparison remains unqualified, as explained below. Timings start before the nonblocking XTest command and end at the first capture matching the expected source pixels. Raw observations retain the last absent frame, first matched frame, poll count and largest capture gap. Command startup, event delivery and capture overhead are included. Requested polling is 2 ms; actual sampling gaps can be much larger. This is injected-action-to-observed-Xvfb-pixels timing, not physical key-to-photon latency or sub-millisecond precision. Page Down measures arrival at the final target, including each editor's motion and syntax/font convergence; it does not rank scroll smoothness or first visual feedback.

| Injected key → observed glyph | Previous Shed median / p95 ms | Current Shed median / p95 ms | Sublime median / p95 ms |
| --- | ---: | ---: | ---: |
| Plain text, 15,000 records | 16.33 / 21.28 | 15.47 / 18.80 | 17.24 / 31.16 |
| Plain text, 150,000 records | 15.99 / 17.74 | 15.57 / 20.70 | 16.07 / 31.55 |
| Java, 15,000 records | 15.35 / 18.56 | 15.42 / 17.68 | 25.01 / 35.26 |

| Page Down → target viewport | Previous Shed median / p95 ms | Current Shed median / p95 ms | Sublime median / p95 ms |
| --- | ---: | ---: | ---: |
| Plain text, 15,000 records | 10.83 / 13.48 | 10.33 / 14.59 | 147.86 / 154.02 |
| Plain text, 150,000 records | 11.29 / 14.39 | 10.47 / 13.49 | 146.98 / 152.84 |
| Java, 15,000 records | 16.60 / 18.79 | 16.45 / 18.98 | 954.41 / 1,006.53 |

Capture gaps reach 7–15.23 ms in these controls. The sub-millisecond differences between previous/current Shed glyph medians are below that precision floor; no external typing speedup is established by those differences. The large plain-text key p95 and small plain-text scroll p95 regress. Sublime's final Java viewport takes much longer to match this template, but the test does not isolate lexer cost, motion or first feedback and cannot support an equivalent engine-speed claim.

Controls reject unchanged input and an already-present target viewport. A strict viewport tolerance avoids mistaking nearly identical rows for the scrolled target; synthetic tests cover that failure. The typed marker is verified through the private display's clipboard, and the entire in-memory source is verified restored at the end. The disk file must remain unchanged. The glyph crop excludes one rightmost column consistently for all editors because a caret can overlap that edge. Target viewport pixels must remain settled after the measurement.

Calibration pilots are excluded from scores and retained separately. They exposed false matches from repeated row text, Home-caret overlap and small dark-theme OCR errors; the final runner uses unique rows, stricter viewport matching and clipboard-backed source verification. Later calibration attempts rejected OCR boxes joined to an adjacent row by a caret. The runner now rejects implausibly tall boxes and moves the caret below the OCR region before calibration. It also waits for the typed glyph to disappear after reset, outside the measured interval, rather than assuming the reset is already visible when the input command returns. [Inference] The earlier reset failure suggested an input/repaint race; source text was not sampled at that exact instant.

Java pilots exposed additional setup assumptions. Selection/foreground changes could expand a difference box to the whole marker, diluting the appended-glyph check. The final crop is restricted to the area after the original marker and must be one character wide. Clipboard reads await exact expected contents with a bounded deadline and retain transient reader errors. Source component focus is explicitly restored afterward. Completion UI is dismissed before navigation, and calibration waits for Page Down to actually become visible before capturing its settled target. A separate Sublime control confirmed basic Page Down with and without the clipboard reader; it does not establish a single cause for every earlier Java failure.

Another attempt stopped during cleanup when a process disappeared while its `/proc` command line was being read. Ownership scanning handles that race, and fixture cleanup runs even if retirement fails. A longer batch then received SIGTERM (exit 143) without an error report; its external cause is unverified. Its owned fixture was identity/source checked and removed after verifying no live fixture process remained. The completed small-text result was retained; the interrupted large-text workload was rerun independently. Interrupted workloads and earlier controls are retained separately. All three qualified comparisons use the same final harness revision.

**The 150,000-line Java comparison failed source verification in Sublime twice.** The AWT clipboard reader reported `UnsupportedFlavorException: Unicode String`. A prototype that refocused and reissued Copy on each retry also failed and was rejected. Its timed-loop AST is unchanged outside the clipboard helper, but its partial samples are not scores. One failure capture still showed the source and another showed a black private display; the cause is not established. Both reports, errors, captures and the rejected runner are retained. No timing comparison is published for this workload. This is an unresolved measurement gap, not a demonstrated Shed or Sublime performance result.

A save-based pilot also exposed a **baseline self-save/external-replacement conflict dialog**. That guard was not weakened. The final interaction benchmark performs no saves, and therefore does not qualify save/watcher behavior; the reproduction capture remains in the evidence.

## Correctness and remaining limits

The final reviewed Java suite passed: **799 total, 792 passed, seven optional measurements skipped, zero failures/errors**. `make build` passed, and packaged changed-class bytecode matches the tested compiled classes. Seven Python detector/ownership tests passed. New tests cover shared backing, old-revision immutability, whole replacements, large and repeated small Unicode deletions, logical-font resolution and one-time deferred service construction. Existing randomized edits, encoding/save, position/checkpoint, Unicode rendering and agent/UI regressions also passed.

The unchanged internal typing probe measures insert through completed source paint, excluding OS input and presentation. It remains separate from the external-input comparison and its existing 16 ms p95 budget is unchanged. Optional skips are glyph/gutter/LSP measurement, Markdown audit and workspace metadata/navigation/status measurement. No full live agent tour, active configured language-server benchmark, native Windows/macOS run or installer/release rollout was performed here.

The next concrete retainers are saved-document/tree duplication and Swing line/position/gap storage. The next startup investigation is bundled-font registration triggering installed-font discovery; any change there needs to preserve font-family lookup, styled text and Unicode rendering. Those paths remain unchanged in this round.

## Reproduction

```sh
python3 scripts/run-portable-tests.py --jdk /path/to/jdk21 \
  --maven /path/to/maven-home --repository /path/to/maven-repository \
  --output /tmp/new-reviewed-tests.json
make build
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' \
  python3 scripts/benchmark-editor-interaction.py \
  --baseline /path/to/preserved-before.jar --candidate target/shed-2.0.0.jar \
  --sublime /path/to/sublime_text --jdk /path/to/jdk21 \
  --pairs 3 --samples 12 --fixture-lines 15000 --language java \
  --output target/new-interaction-run
```

The experimental profiling/typing recipes use explicit paths and reflection for diagnostics. Copy them into a new target directory, review paths and preserve the baseline JAR separately before reuse. They are not production launch settings. Raw JFR recordings remain local in `target/memory-startup-interaction`; JARs, AppCDS archives, compiled classes and JFR binaries are not committed. Reports with significant whitespace are preserved as compressed raw data.

[Raw samples, hashes, diagnostic recipes and qualification evidence](performance/memory-startup-interaction-20261130/metadata.json).
