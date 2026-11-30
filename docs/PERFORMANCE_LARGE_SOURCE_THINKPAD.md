# ThinkPad large-source and typing measurements

The subsequent allocation/checkpoint work and native Linux/macOS/Windows qualification are recorded in [Source allocation and lexical checkpoint qualification](PERFORMANCE_SOURCE_OPTIMIZATIONS.md). This document retains the preceding baseline and its limitations.

The lexer now shares immutable keyword tables between highlighting workers and groups candidates by word length. Previously every worker constructed keyword sets for all languages, and every identifier checked all of that language's keywords. Document/lexical-state caches remain worker-owned. This removes repeated setup/allocation; the current noisy timing samples do not establish a general IDE speedup.

## Model loading

Three FileBuffer loads per size in a fresh JVM per revision, ASCII Java fixtures, no OS-cache purge. These are model construction times, not complete GUI/file/syntax readiness. The revisions ran in blocks, so JIT, host load and filesystem effects confound before/after attribution. Each model load includes the existing large-file indexing/preview path where applicable.

| Approximate MiB | Previous median ms | Candidate median ms | Mode |
| --- | ---: | ---: | --- |
| 1 | 118.24 | 232.81 | editable |
| 10 | 550.57 | 621.37 | editable |
| 50 | 517.29 | 555.64 | bounded read-only |
| 100 | 747.93 | 769.53 | bounded read-only |

50/100 MiB files are bounded read-only views and cannot be presented as equivalent to fully editable buffers. No typing score is claimed for them. Long minified single-line files, non-ASCII large files, save throughput and sustained scroll latency still need separate qualification.

## Actual desktop file readiness and memory

Memory sampling correction: the visual runner waits one second after first verified source glyphs before reading PSS/RSS. The saved screenshot is from glyph readiness, not that later memory sample. These figures are neither steady-state nor peak memory.

Three fresh profiles per editor and size, alternating forward/reverse order, private Xvfb, 1120×760 windows, Java 21 with 64–512 MiB heap bounds, same generated Java source per size. AppCDS is disabled in these direct-JVM comparisons. Source pixels are matched against an OCR-verified independently calibrated crop after geometry verification. This includes startup, file loading and first verified source glyphs, not full-document syntax convergence or equivalent language-service capability.

| Fixture | Previous Shed median ms | Candidate Shed median ms | Sublime 4215 median ms | Candidate / Sublime PSS median MiB |
| --- | ---: | ---: | ---: | ---: |
| 1,094,948 bytes / 15,000 lines | 1054.56 | 1219.75 | 785.08 | 192.37 / 152.59 |
| 10,949,948 bytes / 150,000 lines | 1319.84 | 1316.23 | 3590.62 | 384.83 / 194.30 |

Sublime maps its window earlier in both cases (about 258–320 ms median). On the larger file its final source-marker geometry/glyph criterion takes much longer. These results do not establish that Shed has faster editing or equivalent highlighting to Sublime. Default grammars, fonts, minimap and rendering differ; captures are retained. Shed's approximately doubled proportional memory on the larger fixture is a major remaining target. Requested 20 ms capture polling and geometry queries add overhead. Three-launch p95 values in raw data are maxima, not reliable population tails. Host load changed during the runs, so startup regressions/speedups from the keyword change are unproven.

## Native typing/paint

Unchanged EditorWorkflowProbe, independently compiled against each JAR, three alternating fresh JVMs per revision and size, 75 measured insert/paint samples per revision after warmup. A one-character insertion and synchronous completed source paint are timed; restoration is excluded. These timings exclude OS keyboard dispatch, keyboard-to-photon latency and actual GPU/compositor behavior.

| Java fixture | Previous p50 / p95 ms | Candidate p50 / p95 ms |
| --- | ---: | ---: |
| ~1.04 MiB / 15,000 lines | 4.29 / 10.01 | 4.37 / 9.11 |
| ~10.44 MiB / 150,000 lines | 6.64 / 11.53 | 6.90 / 12.59 |

Both candidate p95 results meet the existing 16 ms edit/paint budget. The larger fixture is slightly slower than the baseline in this sample; no broad typing speedup is claimed. No comparable Sublime typing benchmark has been qualified. There were zero live language servers, but Shed's default Java-server startup attempt failed locally and contributes to opening overhead; this is not a configured-LSP comparison.

## Syntax consistency and bottlenecks

The probe compared full-snapshot token output between both JARs for all 24 built-in file types, including keyword rows, strings and multiline text. Outputs matched exactly. Filtered viewport output also matched each full-snapshot oracle at the tested offsets. Existing reviewed syntax, Markdown and source-foreground tests passed. These are synthetic consistency checks, not exhaustive grammar correctness or semantic/LSP highlighting qualification.

For the 10 MiB model fixture, the candidate's median 4 KiB viewport lexing times were approximately 0.32 ms at the start, 41.75 ms midway and 51.96 ms near the end. The non-Markdown path advances lexical state from the beginning on each request; **reusable lexical checkpoints are the next substantial syntax optimization**, preserving multiline state and cancellation. The Markdown path already has checkpoints and must not be replaced by a second parallel implementation.

The existing 500,000-line synthetic responsiveness benchmark initially reported candidate convergence p95 **258.848 ms**, missing its 250 ms budget; the baseline was 150.325 ms. Completion-index full construction dominated the candidate at 258.848 ms; syntax was 11.212 ms, symbols 107.961 ms and diff 67.420 ms. These are separate operation percentiles, so they must not be added or interpreted as a single synchronous edit. Small completion edits already have an incremental path. Reduce full-build object allocation and profile the actual fallback frequency rather than claiming the index rebuilds on every keystroke. The initial failed result is retained alongside a subsequent alternating recheck. All four recheck processes passed: candidate convergence p95 was 71.730 ms / 89.878 ms. This variability limits attribution; the budget was not relaxed.

## Resize investigation

The reported symptom is whole-window content staying small with black newly exposed borders under Hyprland, launched via `make run .`. A private native X11 test resizes through xdotool (not Java setSize), checks frame/root/content bounds and viewport changes, and preserves source document, TextUI and content. It passes across four sizes. This does not reproduce or verify a fix for the actual Hyprland compositor symptom.

The repository launcher now supplies `_JAVA_AWT_WM_NONREPARENTING=1` for Wayland sessions when unspecified, preserving caller overrides. This is an established Java/XWayland compatibility measure, not a verified cure for this report. The agent/server session already had the variable; the user's launching terminal may differ. No desktop configuration was changed. Direct-JAR/native-packaged launchers bypass this shell mitigation. A separate diagnostic found resize-only syntax scheduling absent; it remains distinct from the whole-window black-border report and was not presented as its fix.

## Verification and evidence

Reviewed suite: 782 tests, 775 passed, seven optional skips, zero failures/errors. Ten launcher checks and three visual-detector tests passed; build and diff checks passed. Focused tests, benchmark fixtures and native resize evidence are retained in [the evidence directory](performance/thinkpad-large-source-20261130/report.json). The initial typing wrapper had a local variable-name error after one baseline launch; the wrapper was corrected and both complete paired runs were repeated. No failed pilot sample is included in the final native typing tables. Benchmarks used disposable homes/configs and private displays, not an OS sandbox, and did not modify personal configuration or launch model/PTY tasks.

Source probes are `src/benchmark/java/shed/LargeSourcePerformanceProbe.java`, `ViewportResizeProbe.java` and the unchanged `EditorWorkflowProbe.java`. Experimental wrappers require this checkout and a preserved baseline JAR; copy them to a new target directory before reuse. The visual runner now accepts `--fixture-lines` and `--language java` for comparable file workloads.

Next performance priorities, in order: profile/reduce large-file load allocations and resident memory; reuse lexical checkpoints for non-Markdown languages; reduce completion full-build allocations while retaining incremental edits; then measure physical input/scroll latency and hostile long-line cases. The data does not support removing correctness checks, Unicode shaping or agent animation behavior to reach a headline startup number.

References: [OpenJDK 21 XWM](https://raw.githubusercontent.com/openjdk/jdk21u/master/src/java.desktop/unix/classes/sun/awt/X11/XWM.java), [GitHub release CLI](https://cli.github.com/manual/gh_release_create), [workflow permissions](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax).
