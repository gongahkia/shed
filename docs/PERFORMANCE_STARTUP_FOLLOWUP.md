# Startup and editor responsiveness follow-up

- Project launch shares a Git root and branch lookup for the current working directory. Explorer enumerates, classifies, and sorts directory entries on a worker. The Swing model applies the prepared rows and preserves surviving nodes, selection, and expansion. Git ignore checks can finish after the rows are available. If a different workspace replaces the panel, old jobs cannot publish into it.
- The first window applies Shed’s colors to the delegates already created from its theme defaults. A runtime theme change still refreshes the delegates. The startup probe sends a real key to the intended editable buffer and checks that undo restores its exact text.
- A single writer queues messages in order for each language server. Replies resolve by request ID, and server-initiated edits still go through the existing review path. The controlled peer exercises a blocked output flush, a completion overtaking a definition, edit ordering, cancellation, and versioned empty diagnostics. An older pull also cannot replace a newer report for the same revision.
- The diagnostic overlay queries the painted line interval and retains the complete report for Problems and gutter markers. The syntax worker installs visible spans first, then warms state checkpoints in bounded slices on the same job slot. The syntax probes check visible spans against a fresh full scan after a deep jump, multiline edit, undo, and rapid buffer switches.

## ThinkPad results

Three pairs of fresh JVMs per fixture, alternating build order, on a Core i7-1355U with Linux x86-64 and OpenJDK 21. Values below are medians in milliseconds. Window time is reported by the JVM when `setVisible` completes. Key, syntax, and Explorer timings include the probe’s readiness polling and a component paint.

| Fixture | Window, before → after | First key painted | First correct syntax | Explorer rows painted |
| --- | ---: | ---: | ---: | ---: |
| Blank | 1,198 → 969 | 1,132 → 966 | | |
| 15,000-line file | 1,044 → 1,108 | 1,203 → 1,330 | 1,152 → 1,280 | |
| Project plus 15,000-line file | 1,177 → 1,034 | 1,436 → 1,290 | 1,406 → 1,248 | 1,220 → 1,059 |
| 2,000-entry project | 1,401 → 884 | 1,467 → 1,036 | | 1,414 → 974 |

The wide project’s startup-content phase fell from 312 to 67 ms and the theme-and-mode phase fell from 37 to 10 ms. A real X11 keystroke inserted text into the intended buffer and undo restored the exact original text in all startup samples.

Five additional pairs put blank-window startup at 962 → 839 ms and first key paint at 944 → 820 ms. In that repeat, the project-plus-file window took 940 → 1,026 ms and first key paint took 1,189 → 1,244 ms. The project-plus-file results varied in direction across the two sets. The standalone file’s first syntax time improved in two of three paired observations and regressed in one. One project-plus-file pair was restarted after the repeat runner was interrupted.

With 3,000 diagnostics, median source component paint fell from 4.15 to 1.25 ms and p95 from 7.23 to 3.08 ms. With no warnings, median paint was 1.13 → 1.29 ms. The probe checked all 3,000 Problems entries, verified that offscreen warnings stayed out of the initial clip, and scrolled to confirm the underline painted at its source line. In the blocked-writer fixture, dispatch of the next UI event fell from 152.28 to 1.31 ms median. The candidate handled the event while the test peer still held the write in each run.

With a definition held by the fixed peer, completion reached the server in 113.69 → 4.24 ms median. Writer queue time fell from 110.37 ms to 0.057 ms. The fixture deliberately held the completion reply until the local popup and first diagnostic had painted. That hold is included in the candidate’s measured round trip. Response-to-paint was 6.78 → 6.89 ms. The probe verified snippet acceptance, document version ordering, delayed diagnostics, empty clears, and buffer isolation.

| Syntax paint on the 150,000-line file | Baseline | Candidate |
| --- | ---: | ---: |
| Deep jump after 1.5 seconds idle | 111.62 | 45.47 |
| Multiline comment edit | 101.75 | 80.59 |
| Undo | 75.21 | 85.57 |
| Two neutral edits | 40.20 | 40.00 |
| Rapid buffer switches | 147.96 | 134.97 |

Every syntax result matched a fresh whole-file scan. An initial pilot showed that a cold worker could hit the 12 ms cooperative slice budget before its first regular checkpoint. The worker now retains the verified line at interruption, and all three final runs warmed through the tail.

## Same-file comparison with Sublime Text

The launcher comparison opened the same 15,000-line Java fixture in five fresh profiles per variant, with forward and reverse launch order. It timed the mapped X11 window and the first screenshot with verified source text. The warmed Shed run used the production launcher with an application class-data archive trained for the exact candidate JAR. Times are median / maximum, in milliseconds.

| Build | Window mapped | Source pixels verified |
| --- | ---: | ---: |
| Baseline Shed | 689 / 744 | 933 / 1,038 |
| Candidate Shed | 638 / 737 | 907 / 1,023 |
| Candidate Shed, warm launcher cache | 497 / 594 | 752 / 837 |
| Sublime Text 4215 | 285 / 315 | 683 / 761 |

The warm candidate was 69 ms behind Sublime at first verified source pixels and 212 ms behind at window map. The pixel check establishes legible source text. Correct syntax is measured separately against the lexer oracle above.

The 150,000-line Java typing fixture ran six alternating pairs of fresh JVMs, with 10 warmups and 25 edits per process. The existing editor workflow probe recorded 150 samples per build. Edit-to-component paint was 1.49 ms median and 2.28 ms p95 on the baseline, and 1.32 ms median and 2.28 ms p95 on the candidate. This measurement starts at the document edit and excludes keyboard delivery, physical display latency, and a running language server. [Typing probe](../src/benchmark/java/shed/EditorWorkflowProbe.java)

## Reproduction

Build the candidate with `make build`. Use a JAR from `d6eb46e9d` as the baseline. The runners use private Xvfb displays and disposable configuration.

```bash
python3 scripts/benchmark-performance-followup.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --baseline /path/to/baseline.jar \
  --candidate target/shed-2.0.0.jar \
  --output target/startup-followup --pairs 3

python3 scripts/benchmark-language-response.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --baseline /path/to/baseline.jar \
  --candidate target/shed-2.0.0.jar \
  --output target/language-followup \
  --compare-language --idle-syntax --pairs 3
```

Use `--case blank --case project-file --pairs 5` for the startup repeat. For the launcher comparison, train a cache for the exact candidate JAR and use the existing launcher benchmark. [Cache setup](PERFORMANCE_THINKPAD_STARTUP_CACHE.md#cache-behavior-and-reproduction)

```bash
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' \
  python3 scripts/benchmark-editor-visual.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --baseline /path/to/baseline.jar --candidate target/shed-2.0.0.jar \
  --sublime /path/to/sublime_text --shed-launcher scripts/shed \
  --candidate-cds-archive /path/to/application.jsa \
  --fixture-lines 15000 --language java --runs 5 \
  --output target/launcher-followup
```

## Verification

`make build` and `git diff --check` passed. The source-reviewed portable suite ran 147 classes in core, Markdown preview, and diagram batches, with 817 passes and six optional skips. The core batch enabled `--measure-lsp`. A focused check initially asserted the old transport method name. The updated check verifies the explicit request remains blocked until its reply while the Swing event proceeds. The final suite passed that check. Tests outside the reviewed set, production language-server latency, and macOS and Windows performance remain unverified.

The launch and editor probes ran on this ThinkPad. Small launch samples and changing system load limit conclusions about the file-only and project-plus-file cases. [Run summary](performance/startup-followup-20261201/summary.json) · [Individual samples and artifact hashes](performance/startup-followup-20261201/samples.json)
