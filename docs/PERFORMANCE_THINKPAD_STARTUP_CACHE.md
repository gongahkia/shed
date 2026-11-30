# ThinkPad: deferred controls and application class caching

The remaining hidden Find/Replace and report controls now initialize on demand. Editor context menus build their actions on first open, each process decodes the bundled window icon once through the Toolkit, and tool activation no longer reinstalls UI delegates throughout the sidebar. Fonts, artwork, document/edit semantics and agent permission checks retain their existing behavior in the qualified cases below.

The Linux launcher also selects a private Java 21 dynamic AppCDS archive. A normal first GUI shutdown trains it; later launches can reuse application class metadata. This is separate from the JDK's default base archive. Direct `java -jar` invocation and CLI/API modes do not use the new launcher cache. Other platforms retain ordinary startup unless an explicit archive is supplied.

## Matched external startup measurement

Five fresh profiles per variant, alternating forward/reverse launch order, same 20,000-line plain-text source fixture, 64–512 MiB Java heaps, private Xvfb and 1120×760 app windows. All Shed measurements include the production launcher, Java selection and (where enabled) automatic cache selection. The warmed archive was copied into each fresh profile's private cache before timing. Sublime Text 4215 uses the same portable binary and source-readiness criterion as the earlier comparison.

| Variant | First verified source pixels median / p95 (ms) | PSS median / p95 (MiB) |
| --- | ---: | ---: |
| Previous Shed build, cache off | 2126.53 / 2471.01 | 195.14 / 201.84 |
| New Shed build, cache off | 1573.70 / 2182.65 | 194.72 / 207.32 |
| New Shed build, warm cache | 1491.93 / 1728.96 | 204.09 / 207.65 |
| Sublime Text 4215 | 566.80 / 645.40 | 153.74 / 155.92 |

The observed median is about 26% lower for the deferred UI build and 30% lower with the warm class cache, relative to the previous build in this run. The cache adds about a 5% median reduction relative to the new build with caching disabled; that incremental result is small relative to launch-to-launch variability. Warm Shed still takes about 2.6 times as long as Sublime on this criterion. The cache uses additional disk space and did not reduce proportional memory in this run.

**These are provisional observations, not a stable speedup estimate.** Host load fell from about 9.5 to 7.3 and individual launch timings vary substantially. Requested 20 ms screenshot polling, geometry queries, rendering, scheduling and capture add overhead; the maximum observed capture gap was about 62 ms. The p95 is simply the maximum of five launches. Filesystem/font caches were not purged. This is neither cold-boot timing nor physical input/display latency, and no LSP, model or extension workload was configured. The earlier lower-load ThinkPad figures are historical and should not be compared directly to this run as a regression test.

## Matched internal workflow check

The unchanged EditorWorkflowProbe was compiled independently and run in six alternating fresh JVMs per build, with 150 measured edits and 150 picker rankings per build. It invokes the editor through its probe classpath, so this check excludes the production launcher and AppCDS. Its milestones differ from the external first-glyph criterion above.

| Measurement | Previous p50 / p95 | New p50 / p95 | Existing p95 budget |
| --- | ---: | ---: | ---: |
| Window visible (ms) | 832.96 / 4898.58 | 895.85 / 1136.26 | 2000 |
| Source painted (ms) | 1028.28 / 5635.58 | 1146.85 / 1396.26 | 3000 |
| Full workbench ready (ms) | 1045.28 / 5677.58 | 1187.85 / 1430.26 | 10000 |
| Edit through completed paint (ms) | 3.63 / 15.92 | 2.55 / 5.62 | 16 |
| 50,000-path ranking (ms) | 10.01 / 19.39 | 10.08 / 17.92 | 50 |
| JVM RSS (MiB) | 210.84 / 224.18 | 214.36 / 219.13 | 768 |
| Used heap (MiB) | 50.21 / 51.90 | 49.28 / 49.64 | 384 |

The candidate passes all existing p95 budgets in this run. The previous build fails the window and source budgets because of one 5.7-second startup outlier; that failure is retained. The internal table uses the runner's nearest-rank p50 (the lower middle sample for six launches). **The new build's internal p50 startup is higher, not lower.** Together with the external results and changing host load, this means the measurements do not establish a consistent cold-start improvement. The changes remove known eager work and preserve qualified behavior, while a quieter follow-up is needed to estimate their startup benefit reliably. The editing engine and path-ranking algorithms were not changed; these samples do not establish a typing speedup or statistical non-inferiority.

## Functional qualification

- Reviewed non-native suite: 782 tests, 775 passed, seven optional measurement/audit skips, zero failures/errors. The skips are the glyph, gutter, LSP, Markdown audit, workspace metadata, navigation and status opt-in measurements.
- Focused component and agent API tests passed. New tests cover an inert Find shell, deferred report creation and retained appearance, and visually identical icon pixels over light/dark backgrounds.
- Actual private-display checks passed Find/Replace with two matches, next-match navigation, replacement plus undo, Go to Line, lazy context-menu actions and read-only guards, report visibility/fonts/colors, source TextUI/highlighter preservation and unchanged source content. Both light and dark themes passed.
- All ten tools passed first use/reuse, state preservation, report-to-primary navigation, detach/reattach, agent catalog and restored Language selection.
- The actual launcher passed cold archive creation, shared application-class loading on the next launch, and normal GUI shutdown with an intentionally corrupt archive falling back to ordinary loading. The valid training archive is 27,115,520 bytes. Corruption does not automatically repair the selected archive; remove that cache file to retrain.
- Nine synthetic cache/launcher tests, seven existing Java-resolver tests and three visual-readiness/geometry tests passed. A disposable staged `make install`/`make uninstall` passed. `make build`, packaged class byte checks and `git diff --check` passed.

No personal desktop windows were opened. Native tests used trusted fixtures and private displays, not an OS confinement mechanism; no PTY or model execution was qualified here. No unrelated processes, desktop configuration or personal Shed settings were changed.

## Benchmark corrections and excluded attempts

Three failed visual pilots remain in the evidence directory. A saved failure capture shows the correct source text at a different position and size: a late application layout/centering step can override the benchmark's first resize. The runner now verifies geometry before each source-pixel sample and corrects drift; a regression test rejects sampling at displaced geometry. Previously accepted samples still had to match the correct glyph pixels, but failed pilot samples are not included in the final result.

One launcher pilot also failed before window mapping and its log contains a generic `NoClassDefFoundError`. Its phase/cause remains unverified; the final complete run and native functional checks did not reproduce it. This is recorded rather than attributed conclusively to host load or treated as a product fix.

## Cache behavior and reproduction

A once-per-runtime flag-support guard was added after the timed run: unsupported Java 21 implementations retain plain startup. The final native cold/warm/corrupt checks include this guard, but its incremental cold probe and warm file-test overhead were not timed. The table therefore measures the preceding helper, with the same candidate JAR and launcher.

Automatic caching is Linux-only and lives under `${XDG_CACHE_HOME:-$HOME/.cache}/shed/cds`. The owner-only directory must pass ownership/permission and symlink checks. Cheap file metadata identities select archives for the JAR/Java executable; the JVM performs its own archive compatibility validation. New builds use a new identity, concurrent cold launches train distinct files, and old numeric archive files are pruned on new training selection (three previous files retained, plus the next completed archive in ordinary serial use).

Use the source launcher normally:

```sh
make run .
```

Close the GUI normally once, then reopen to test the warm cache. To compare with caching disabled:

```sh
SHED_CDS=0 make run .
```

`SHED_CDS_ARCHIVE=/absolute/path/archive.jsa` selects an existing explicit archive for diagnostics. Unavailable automatic caching falls back to the ordinary launcher. An invalid archive can emit a JVM warning and fall back; this was checked with a corrupt archive, not every possible JVM/storage failure. Cache creation adds work at shutdown and archives occupy disk space; no measured bound on shutdown overhead is claimed. Native packaged launchers were not modified or performance-qualified.

For the full visual comparison, preserve the preceding JAR, train an archive for the exact candidate JAR/path, and use:

```sh
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' \
  python3 scripts/benchmark-editor-visual.py \
  --baseline /absolute/path/before.jar --candidate target/shed-2.0.0.jar \
  --sublime /absolute/path/sublime_text --jdk /usr/lib/jvm/java-21-openjdk \
  --candidate-cds-archive /absolute/path/application.jsa --shed-launcher scripts/shed \
  --runs 5 --output /absolute/path/new-results
```

The [evidence directory](performance/thinkpad-startup-cache-20261130/metadata.json) contains raw results, hashes, compressed suite/class-loading logs, calibration/verified captures and separate failed pilots. Its experimental wrappers refer to this checkout and should be copied into a new `target/` directory with a preserved baseline JAR before reuse. They are not general-purpose safe runners. The [Java 21 launcher documentation](https://docs.oracle.com/en/java/javase/21/docs/specs/man/java.html) describes `AutoCreateSharedArchive`, `SharedArchiveFile` and `-Xshare:auto`.
