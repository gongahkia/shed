# Current ThinkPad comparison with Sublime Text

The newer [memory, startup and matched-input report](PERFORMANCE_MEMORY_STARTUP_INTERACTION.md) includes fresh Sublime measurements and explicit qualification gaps. The [undo, endpoint-lookup and painting report](PERFORMANCE_EDIT_PATH_OPTIMIZATIONS.md) records the intervening product change. The figures below remain a historical snapshot.

Sublime remains ahead on window startup, and Shed still uses more proportional memory. Warm application-class caching narrows the small-file text-readiness gap. Shed reaches the large-file text-marker criterion earlier, but that does not establish faster equivalent highlighting or editing. This run does not establish Sublime parity.

## Conditions

ThinkPad i7-1355U, Omarchy Linux x86-64, Java 21, Sublime Text 4215. Actual system load during the large-file launches ranged from 9.33 to 13.00; this was not an idle-machine run. No competing local agent test/build work ran alongside the measurements, but other host work was not stopped. Absolute times should not be compared directly to previous, lower-load sessions.

Five alternating launches per variant and size: preserved pre-source-optimization Shed (`3962beb6f`), latest Shed with caching disabled, latest Shed with a trained warm AppCDS archive, and Sublime. All Shed variants use the current production launcher. The exact current JAR is unchanged from the product change `808a56e4a`. Warm shared loading of `shed.Texteditor` was verified in a separate private-display launch.

Each process gets a fresh home/configuration, 1120×760 app window on private Xvfb, and the same Java source for that size. The files contain 15,000 / 150,000 lines and 1,094,948 / 10,949,948 bytes. There is no OS-cache purge, live language-server session or physical-display latency measurement. The warm archive is deliberately copied into the new private profile before timing. Five-launch p95 values are maxima, not reliable population-tail estimates.

## Latest Shed versus Sublime

| Fixture / variant | Window mapped median ms | First source glyphs median ms | PSS median MiB |
| --- | ---: | ---: | ---: |
| ~1.04 MiB / Shed cache off | 2,008.55 | 2,654.99 | 198.25 |
| ~1.04 MiB / Shed warm cache | 1,381.51 | 1,901.41 | 182.77 |
| ~1.04 MiB / Sublime | 566.03 | 1,460.87 | 162.08 |
| ~10.44 MiB / Shed cache off | 2,693.06 | 3,713.80 | 306.20 |
| ~10.44 MiB / Shed warm cache | 1,590.04 | 2,533.32 | 280.90 |
| ~10.44 MiB / Sublime | 568.57 | 7,957.12 | 205.77 |

Warm Shed still maps about 2.4–2.8 times later than Sublime. For the smaller file its first verified text arrives about 30% later, and PSS is about 13% higher. Large-file PSS is about 37% higher with the warm cache and 49% higher without it. These are observations under this workload and host load, not stable overhead guarantees.

The previous build's PSS medians were 200.43 / 381.28 MiB. The current cache-off medians are 198.25 / 306.20 MiB, about 1% / 20% lower in this paired run. Its text-readiness medians were 2,663.19 / 3,287.68 ms versus current cache-off 2,654.99 / 3,713.80 ms. Thus this run does not show a consistent cache-off startup improvement from the source optimizations; the large-file sample regressed. The warm-cache large-file p95 was 5,025.74 ms, worse than cache-off 4,672.19 ms despite its better median, reinforcing the variability.

**The readiness criterion checks source glyphs, not completed syntax.** The retained Shed capture still has pending syntax colors; Sublime has colors and a minimap. Fonts, grammars and rendering differ. There is no qualified common full-highlighting or Sublime typing result here. A fast large-file marker score must not be presented as an overall win against Sublime.

Correction to earlier labels: the runner samples PSS/RSS after waiting one second following first source glyphs. In this run the sample completed about 1.01–1.30 seconds later. The runner now records that delay, and earlier report wording has been corrected. Screenshots are captured at glyph readiness, before the later memory sample. These memory figures are neither peak nor steady-state memory.

## Shed typing and budget failures

The unchanged `EditorWorkflowProbe` ran six alternating fresh JVM pairs per size, with 150 measured insert/completed-source-paint samples per revision. Its direct-JVM launch excludes the shell launcher and AppCDS. Restoration is excluded from the timed edit. It measures neither physical keyboard-to-photon latency nor an equivalent Sublime operation.

| Fixture | Previous p50 / p95 ms | Latest p50 / p95 ms | Existing 16 ms p95 budget |
| --- | ---: | ---: | --- |
| ~1.04 MiB | 9.82 / 19.51 | 9.82 / 19.90 | both miss |
| ~10.44 MiB | 8.46 / 14.46 | 8.39 / 13.50 | both pass |

The small-file miss is retained; the budget was not relaxed and the sample was not discarded. Host load and differing background work around each launch limit attribution. The native probe's default attempted Java language-server start failed in both revisions; zero language servers were running during measurements. This is not a configured-LSP performance comparison.

A separate instrumented diagnostic used two alternating fresh JVM pairs and 50 measured samples per revision, recording event-thread CPU time alongside wall time. Previous wall/CPU p95 was 26.26/16.82 ms; latest was 23.81/17.48 ms. These are separate percentiles and must not be subtracted. CPU itself exceeds 16 ms in this smaller diagnostic, so the miss cannot be attributed solely to scheduling or display waits. Instrumentation, process count and host load differ from the primary typing run; this is a follow-up diagnostic, not a replacement score.

The follow-up candidate-only JFR recording used 300 measured edits plus warmup and 256-frame stacks. Fifteen execution/native-method samples could be attributed specifically to the insertion or paint calls. Five sampled stacks started in native font shaping; three in `Vector.indexOf` reached through `BoundedUndoManager.trimEdits` and its repeated `edits.contains` cleanup. Other sampled edit stacks included `LspController.existingLspClient` resolving the workspace root through filesystem metadata checks. These are small sampling counts, not CPU-time percentages or proof that one method explains the p95 miss. The retained stacks identify useful investigations: avoid redundant undo cleanup for no-op trims, avoid repeated filesystem root discovery in language-client lookup, then examine layout reuse while preserving Unicode shaping.

## Verification and next targets

Both visual comparisons completed all 20 timed launches per size, source-integrity checks and private-fixture cleanup. Both typing comparisons completed all 12 launches per size. Three readiness/geometry detector tests passed. The production JAR did not change, so the previously passed full reviewed Java suite was not repeated for a benchmark-label/documentation change. No installer or release rollout was performed.

The first short profiling wrapper failed in its post-processing because its candidate-only run still attempted to summarize a missing baseline. The private process had completed, and fixture cleanup ran. The wrapper was corrected and rerun; its failed output is retained and excluded from numeric comparisons. A short recording provided too few attributable samples, so a longer diagnostic was recorded. JFR export used explicit full stack depth for attribution. Neither profiled run replaces the unprofiled paired measurements.

The next priorities are startup work before the first window, the CPU cost of the small-file edit/paint path, and large-file retained memory. A quieter repeat is needed to estimate stable timings. More lexer-allocation tuning alone will not establish progress on those gaps. Comparable external key-to-pixel and viewport-highlighting benchmarks for both editors remain necessary before claiming editing parity.

[Raw results, hashes and machine-specific reproduction recipes](performance/sublime-current-20261130/metadata.json) and [the comparison visualization](performance/sublime-current-20261130/comparison.html) are retained. Preserve or rebuild the baseline JAR separately; the warm archive must be trained for the exact candidate JAR and path. No binaries or class archives are committed.
