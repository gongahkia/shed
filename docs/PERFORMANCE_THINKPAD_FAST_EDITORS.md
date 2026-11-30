# ThinkPad optimization and fast-editor comparison

Follow-up: [deferred Find/report UI and Linux application-class caching](PERFORMANCE_THINKPAD_STARTUP_CACHE.md), with a corrected geometry check and a separate higher-load matched run.

Shed now defers unopened tool controls until first use. On this ThinkPad, final matched runs show lower startup time and startup memory. Sublime Text still reaches visible source substantially sooner. This is a local, small-sample comparison, not a universal editor ranking.

## Product change

A startup profile identified hidden tool construction as a material interval (849.7 ms in the separately instrumented, loaded-host JFR run). ToolWindowHost previously constructed every tool, including Source Control, Debug, Tasks, Tests, Problems, Replace, Search, Language, Results and Chat, even with both docks hidden.

`LazyToolSurface` retains a stable dock container but creates its actual controls/listeners once on explicit access. Passive notifications and appearance refresh do not construct unopened tools. Typed controller access and the semantic agent catalog still materialize the required controls. Showing a dock, restoring a visible or detached tool, report navigation and detach/reattach retain the existing presentation containers. Closing an unused tool does not construct it.

Tradeoff: construction moves to first access; this is not background prewarming. The actual UI qualification's first-open-and-reopen sequence took approximately 52–515 ms depending on tool under concurrent host load. Those values include two show calls and existing styling/refresh work, not just construction. Subsequent use retains state. No default font, theme, permission, source model, user configuration, edit transaction or agent behavior was intentionally changed.

## Final common GUI comparison

All values are measured on this ThinkPad; no macOS numbers are used. Five fresh profiles per application, alternating forward/reverse order, same 20,000-line plain-text file, private Xvfb display and window size. The file is 1,379,952 UTF-8 bytes, including a source-only marker. No LSP or user extensions were configured. The two Shed JARs use the same 64–512 MiB heap bounds.

The shared criterion is **first verified source glyph pixels**, using an independently calibrated marker crop for each application, normalized to ignore syntax color changes. OCR is used only in untimed calibration, not measured launches; calibration and final captures were inspected. Window mapping alone is insufficient. Measured time includes window resizing to 1120×760. Image capture and requested 20 ms polling add overhead (final maximum observed poll gap about 29 ms). These are readiness upper bounds, not physical keyboard or display-scanout timings. There is no window manager or physical GPU/compositor in this test.

| Application | Source pixels median / p95 (ms) | Settled total PSS median / p95 (MiB) | Summed RSS median / p95 (MiB) |
| --- | ---: | ---: | ---: |
| Shed before | 1186.06 / 1295.30 | 219.04 / 228.22 | 232.02 / 240.84 |
| Shed after | 930.53 / 964.33 | 197.50 / 202.24 | 210.18 / 214.89 |
| Sublime Text 4215 | 284.78 / 288.68 | 172.31 / 176.88 | 216.73 / 221.27 |

In this run, Shed's median verified-source time is approximately **22% lower**, and median PSS approximately **10% lower**, after deferring tools. Shed still takes about **3.3 times as long as Sublime** to reach this source-readiness criterion. Optimized Shed uses about **15% more proportional memory** than Sublime in this fixture. PSS attributes shared pages proportionally across processes; summed RSS counts shared pages repeatedly. Sublime includes its six scoped main/helper processes, while Shed has one JVM. The shared Xvfb server is excluded from both.

These are different applications with different bundled features, font sizes and default rendering. This is a core plain-file comparison, not feature parity with project analysis, plugins, rich previews or active agents. Timing of comparable Sublime typing, search, scrolling and large-file behavior has not been qualified. Zed and VS Code were not measured.

## Matched Shed workflow check

The existing EditorWorkflowProbe is unchanged and compiled independently against the JARs. Six fresh JVMs per revision, alternating each launch and reversing order each pair; 150 pooled measured edits and picker rankings per revision after the existing warmups. This preserves the original 1,380,000-byte, 20,000-line fixture, one-second settling interval and 64–512 MiB heap. These internal readiness milestones differ from the external pixel check above and should not be mixed into a single startup statistic.

| Measurement | Before median / p95 | After median / p95 | Existing p95 budget |
| --- | ---: | ---: | ---: |
| Window visible (ms) | 916.55 / 1381.50 | 743.22 / 1000.39 | 2000 |
| Source painted (ms) | 1089.25 / 1621.50 | 910.01 / 1240.39 | 3000 |
| Full workbench ready (ms) | 1103.25 / 1643.50 | 931.22 / 1271.39 | 10000 |
| Edit to completed paint (ms) | 2.20 / 4.79 | 2.38 / 4.55 | 16 |
| 50,000-path ranking (ms) | 9.03 / 13.41 | 9.55 / 13.41 | 50 |
| JVM RSS (MiB) | 233.36 / 238.97 | 214.67 / 218.05 | 768 |
| Used Java heap (MiB) | 72.50 / 74.16 | 49.38 / 50.69 | 384 |

Both revisions pass all existing budgets in the final alternating run. Median full-workbench startup is about **16% lower** and median resident memory about **8% lower** after the change. Typing and ranking remain in a similar range; these small samples do not establish statistical non-inferiority or an improvement to the editing engine. Heap is live occupancy without forced GC, not retained-memory or leak evidence. "Full workbench" in this unchanged probe means source, menus and dock hosts are ready; unopened tools are deliberately no longer constructed at startup.

## Neovim reference

Installed Neovim 0.12.6, ten fresh clean headless launches of the original 1,380,000-byte, 20,000-line fixture with explicit first-line/count checks: **13.31 ms median / 15.31 ms maximum** to buffer-ready, approximately **13.16 MiB median RSS**. This excludes a GUI, terminal renderer, screen painting, language servers and user plugins, so it is a lower-overhead reference only and is intentionally excluded from the GUI rankings. It does not establish equivalent end-user latency.

## Qualification, excluded attempts and limits

- Reviewed suite: **779 tests, 773 passed, six optional measurement skips, zero failures/errors**. Two new lifecycle tests exercise unused disposal, first construction, appearance initialization and retained state.
- Actual virtual-display tool qualification passed all ten tools, repeated access/state, source/revision/dirty-state preservation, report-to-primary navigation, detach/reattach, the full agent catalog and restored Language selection. Its explicit success marker is required; process exit alone is insufficient.
- Two Python readiness checks reject blank/wrong text and accept glyphs despite coloring changes. `make build`, packaged-class byte comparison and `git diff --check` passed.
- Initial visual pilots failed because the window title did not contain the filename and OCR could not read small source glyphs. Corrected calibration uses enlarged grayscale crops; explicit source markers and inspected captures validate final samples. Sublime was switched to its foreground/multi-instance mode, and scoped detached crash helpers were included in memory and cleanup. Pilot data is retained separately and is not counted in final results.
- Early block-ordered workflow runs occurred at load averages around 9–13 and missed window/edit budgets in both revisions. They are retained, not presented as passes. A high-load visual run also remains separate. The final alternating workflow run occurred as load fell roughly 5→3; the final GUI comparison roughly 3→2. No unrelated process was killed, no cache was purged and no power/desktop/system setting was changed.
- An initial Neovim diagnostic used the cursor's current line; the qualified run explicitly reads the first buffer line. Earlier failed diagnostics are not latency samples.
- Every GUI application used fresh disposable native/JVM directories and a private display. Helpers were retired by their launch group or verified executable directory plus unique fixture arguments. This is trusted local benchmark ownership, not an arbitrary-process confinement qualification; no PTY or shell-input benchmark was added.
- Startup p95 is the maximum of only five/six launches, not a well-established population tail. This host was not globally idle, and runs used warm/uncontrolled filesystem/font caches. No battery/power-efficiency, physical input/scroll smoothness, language-server or real-model agent-overhead claim is made.

## Evidence and reproduction

Raw data is in [the evidence directory](performance/thinkpad-fast-editors-20261130/metadata.json): `visual.json`, `alternating.json`, `nvim.json`, `tool-smoke.json`, compressed reviewed-suite results, JFR/profile output, and separate busy/pilot reports. Both candidate JAR hashes match, and the final visual report records the exact benchmark-script hash. Original measured workflow/Neovim/tool wrappers are retained as experimental reproducers; they describe this checkout and require the preserved baseline JAR under `target/thinkpad-optimization/`.

Use the official [Sublime Text archive](https://www.sublimetext.com/download) for the temporary comparator. This run used the portable 4215 Linux x64 archive and no system installation. Hashes and the exact URL are in `metadata.json`.

From the repository root, after preserving a pre-change baseline JAR and building the candidate:

```sh
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' \
  python3 scripts/benchmark-editor-visual.py \
  --baseline /absolute/path/baseline.jar --candidate target/shed-2.0.0.jar \
  --sublime /absolute/path/sublime_text --jdk /usr/lib/jvm/java-21-openjdk \
  --runs 5 --output /absolute/path/new-results
```

This opt-in runner needs Linux `/proc`, Java 21, Xvfb/xauth, xdotool, Tesseract and Pillow. It starts no visible personal desktop windows. The source marker is verified rather than timing the return of a launcher or accepting an empty window. Human inspection of calibration captures remains part of qualifying a new renderer/font/platform.
