# Undo, endpoint lookup and source-paint optimization

The newer [memory, startup and matched-input report](PERFORMANCE_MEMORY_STARTUP_INTERACTION.md) repeats ThinkPad measurements against this product and adds current Sublime controls, including unresolved qualification gaps. The figures below describe this preceding round.

The three profiled paths now avoid redundant work: undo trimming avoids whole-history membership scans, absent language endpoints avoid filesystem root discovery, and source foreground painting reuses bounded text layouts. The paired ThinkPad runs show lower typing/paint latency, including event-thread CPU time. This does not establish Sublime parity or a universal memory reduction.

## Behavior and limits

### Undo accounting

`UndoManager` calls `trimEdits` even when its range is empty. The old override scanned byte-accounting keys and searched the retained vector for each key on every call. Empty trims now return immediately. Actual trims remember the removed range and remove its byte entries only when no equal edit remains in history. Replacement edits receive a bounded metadata cleanup when entries exceed retained history size.

The byte limit calculation still walks retained history; eviction still respects both byte and entry limits and Swing's undo/redo order. It is not a constant-time undo manager. Tests cover branching after undo, repeated eviction, whole-document compounds, cancellation, policy changes, and 2,000 successive replacement edits without stale metadata accumulation. No-op trimming does not silently retain unbounded discarded edits.

The first implementation rebuilt the metadata map on every real eviction. The benchmark found higher allocation and a default-limit timing regression. That prototype was rejected; its report is retained separately. The final implementation limits ordinary eviction cleanup to the removed entries, with general metadata rebuilding reserved for replacement/duplicate edge cases.

### Language endpoint lookup

Local-client and remote-endpoint lookup first check whether an endpoint for the buffer's extension exists. Empty or unrelated endpoint maps do not invoke filesystem root discovery. A matching extension still resolves the current root and selects the exact `(extension, root)` entry. This preserves root changes, multi-project selection and restart/removal behavior without introducing a stale filesystem cache. Matching active languages can still perform filesystem checks; this patch does not claim to remove all filesystem work from LSP operations.

The new pure lookup tests make the root callback fail if invoked for an absent/unrelated language, verify exact root selection across two same-language servers, and check removal, restart and root-resolution errors. They do not start a server or replace configured-server E2E qualification.

### Layout reuse

`SourceTextForeground` previously constructed an attributed string and `TextLayout` for each tab-delimited run on every paint, then measured its width again. It now caches the shaped layout and the same integer advance previously returned by `FontMetrics.charsWidth`. Keys include exact text, clipped lexical/semantic colors in application order, font, foreground, font metrics and the graphics font-render context. Keys therefore distinguish font/style/scale/rendering-context changes; tab expansion, selection, backgrounds, carets and agent decorations remain outside the cached foreground layout.

The cache belongs to the source foreground and is limited to 128 entries and 65,536 source UTF-16 units. Runs over 4,096 units or with over 256 color applications are rendered without retention. This bounds retained inputs and entries, not an exact byte size for JVM glyph/layout objects. The cache stores text and layout metadata, not documents or panes. It retains the original shaping path, rather than replacing Unicode shaping with per-character drawing.

Tests compare reused and freshly built paints after text/font/color/tab changes, selection, emoji, combining marks, Indic, RTL and CJK text at 1×, 1.25×, 1.5× and 2×. Reuse and eviction limits are checked separately. Existing source geometry, selection, highlighter, completion and grapheme tests also passed locally. Complex document views that Swing routes outside `SourceTextForeground` retain their existing rendering path; the Unicode microbenchmark did not show an allocation reduction and is not presented as a new Unicode fast path.

## Paired measurements

Baseline product is `808a56e4a` (the preceding source-allocation refinement; preserved from checkout `76142da54`). Final product code is `a92171128`. The GUI typing probes compile against the preserved baseline JAR and operate on both revisions. Baseline/candidate JAR and probe hashes are retained. All local builds and correctness tests finished before serial performance runs. No personal desktop windows were opened.

### ThinkPad source/edit controls

Three alternating fresh JVM pairs; 25 samples per operation in each JVM (75 per revision). Undo operations append one character at an already full 32/128/500/2,000-entry history and verify exact retained bytes/counts plus undo/redo. Setup is excluded. Painting uses actual offscreen source views after ten warmup paints, unique ASCII/Unicode lines, and three scales (1×, 1.25×, 2×). Nonblank pixel checksums must match baseline/candidate across every process. Allocation is cumulative current-thread bytes, not resident or peak memory.

| Operation | Previous median ms | Current median ms | Previous/current allocation KiB |
| --- | ---: | ---: | ---: |
| Undo bookkeeping, 32 entries | 0.0430 | 0.0308 | 0.56 / 0.48 |
| Undo bookkeeping, 500 entries | 0.1023 | 0.0281 | 0.50 / 0.48 |
| Undo bookkeeping, 2,000 entries | 0.7622 | 0.0630 | 0.50 / 0.41 |
| ASCII source paint, 1× | 1.1744 | 0.3859 | 74.23 / 8.90 |
| ASCII source paint, 2× | 1.6502 | 0.6374 | 80.91 / 12.21 |
| Unicode source paint, 1× | 0.2461 | 0.2165 | 11.38 / 11.38 |

These controls isolate repeatable work but do not cover all first-use, long-line, active-LSP or graphics-driver scenarios. The Unicode timing variation with unchanged allocation on its fallback view should not be attributed to the new layout cache.

### Actual private-display typing

The unchanged main `EditorWorkflowProbe` ran six alternating fresh JVM pairs per size, with 150 measured one-character insert/completed-source-paint samples per revision. Restoration is excluded. Launches use direct JVMs, without the shell launcher or AppCDS. These timings exclude OS keyboard delivery, compositor/GPU presentation and physical display latency.

| Java fixture | Previous p50 / p95 ms | Current p50 / p95 ms |
| --- | ---: | ---: |
| ~1.04 MiB / 15,000 lines | 3.30 / 29.14 | 1.51 / 2.46 |
| ~10.44 MiB / 150,000 lines | 3.70 / 8.88 | 1.65 / 2.64 |

Both current p95 values pass the unchanged 16 ms budget. Three of six baseline small-file processes had elevated tails; those samples remain included. The current small-file per-process p95 range was 2.01–5.42 ms. Host load varied around 3 during that run; these are within-run observations rather than a statistical guarantee or a direct comparison to the earlier heavily loaded session.

The separate two-pair CPU diagnostic (50 samples per revision, instrumentation added) measured wall/CPU p95 of 7.20/6.93 ms before and 2.40/2.24 ms after. These are separate percentiles, not values to subtract. The independent CPU result supports lower execution cost rather than attributing the entire change to scheduling.

Memory is mixed: startup RSS p50 was 207.73 → 202.46 MiB on the smaller file and **312.48 → 339.92 MiB** on the larger file. Used heap p50 was 55.17 → 52.34 MiB and 114.42 → 118.00 MiB respectively. This patch deliberately retains bounded layouts, and JVM/GC behavior also varies; the RSS difference is not isolated to the cache. No across-the-board memory improvement is claimed. Picker p95 also rose from 11.73 to 14.17 ms on the smaller fixture and 11.19 to 12.24 ms on the larger one; its algorithm was unchanged.

## Correctness and remaining qualification

The final local reviewed suite passed: 795 total, 788 passed, seven optional measurements skipped, zero failures/errors. `make build` and packaged-class identity checks passed. Actual private-display deep scrolling, an unclosed-comment edit, color convergence and undo restored exact original source content; fixture cleanup passed. Zero language servers were running in the typing workload; existing Java-server startup attempts failed in both revisions, so configured-LSP performance remains outside these results.

Native CI results and the macOS baseline rendering investigation are recorded with the raw evidence. No failing rendering assertion is suppressed. Windows still lacks the reviewed fixture runner; standalone correctness-checking source/pixel probes are used there, rather than claiming full JUnit or GUI qualification.

[Native run](https://github.com/gongahkia/shed/actions/runs/46375166410): Linux passed 62 selected reviewed tests and both source/edit-path probes. Windows passed both invariant probes. macOS passed the probes, including all six baseline/candidate pixel controls, but its job remains **failed**: 59 selected tests passed and three pre-existing `SourceTextForegroundTest` stock-versus-source pixel comparisons failed. The same three methods also failed when rerun on the preserved baseline in the same job (3/3). The two new cache rendering/bounds tests passed on macOS. This establishes baseline reproduction and controlled pixel preservation, not full macOS rendering qualification; that stock-versus-source quality issue remains unresolved. The first native attempt stopped before the macOS benchmarks; the follow-up retained the failing checks and ran the independent measurements without suppressing those failures.

| Native environment | Undo at 500 entries median ms, before → after | ASCII source paint at 1× median ms, before → after |
| --- | ---: | ---: |
| Hosted Linux x86-64 | 0.0885 → 0.0442 | 1.8103 → 0.5878 |
| Hosted macOS ARM64 | 0.1084 → 0.0345 | 1.3142 → 0.4712 |
| Hosted Windows x86-64 | 0.0946 → 0.0465 | 1.5790 → 0.6942 |

ASCII paint allocation fell by about 88% on all measured environments. Fonts and rasterizers differ between hosts, so these are paired changes within each environment, not OS rankings. The unchanged Unicode fallback control's median increased on hosted Linux (0.2494 → 0.3016 ms); its allocation was unchanged. No general Unicode rendering speedup is claimed. Intel macOS and ARM64 Windows/Linux remain unqualified.

The existing optional skips cover glyph/gutter/LSP performance, Markdown audit and workspace metadata/navigation/status measurements. No full live agent tour was run; source/agent behavior remains covered by reviewed regressions. No new Sublime comparison was run after these changes, so the preceding Sublime report remains a historical snapshot.

## Reproduction

```sh
python3 scripts/benchmark-edit-paths.py \
  --baseline /path/to/preserved-before.jar --candidate target/shed-2.0.0.jar \
  --jdk /path/to/jdk21 --pairs 3 --output target/new-edit-path-run
python3 scripts/run-portable-tests.py --jdk /path/to/jdk21 \
  --maven /path/to/maven-home --repository /path/to/maven-repository \
  --output /tmp/new-reviewed-tests.json
```

[Raw samples, hashes, rejected prototype and private-display recipes](performance/edit-path-optimization-20261130/metadata.json) are retained together. Experimental typing/viewport wrappers contain explicit paths and must be reviewed/copied into a new target directory beside a preserved baseline JAR before reuse. The public headless edit-path runner works across the tested native Java platforms. No binaries or class archives are committed. Installer expansion and release rollout remain deferred.
