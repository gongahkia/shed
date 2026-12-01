# Completion, diagnostics and syntax response on the ThinkPad

The [startup and transport follow-up](PERFORMANCE_STARTUP_FOLLOWUP.md) measures pipelined language-server replies, diagnostic viewport painting, and idle syntax checkpoint warming.

## Editor behavior

- The completion worker ranks indexed words with the existing scores, locality weighting and snippet merge rules. The editor snapshots the active pane, buffer revision and caret before submitting the request. It checks those again before showing or accepting a result. Local suggestions can appear while the language server is busy. A successful server result replaces them, and an empty server result leaves the local fallback available. The completion metrics split worker queue time, transport queue time and request round trip.
- The client accepts versioned diagnostics only for the current open-document version. A newer accepted report replaces the previous one, including when the new list is empty. The editor batches presentation in a 24 ms window and maps source ranges on a worker. It checks the buffer, pane, snapshot and diagnostic report before painting. Servers that omit the optional version still work, with the version observed at receipt. A late unversioned report can still describe older text. [LSP 3.17 push diagnostics](https://github.com/microsoft/language-server-protocol/blob/gh-pages/_specifications/lsp/3.17/language/publishDiagnostics.md)
- The lexer reuses the common untouched suffix across edit bursts when its state reconverges. Interrupted scans retain verified checkpoints for the same text snapshot. Multiline comment searches stay within the current line. The viewport scheduler reuses work covering the visible range, and the painter retains only the verified prefix of old colors after an edit. [Xi’s incremental highlighting analysis](https://xi-editor.io/docs/rope_science_11.html)

## ThinkPad results

Linux x86-64, Core i7-1355U, OpenJDK 21.0.13, private Xvfb at 1440 × 900. Each fixture uses three fresh JVMs per build, alternating build order. Values are median / maximum in milliseconds.

| Java viewport operation | 15,000 lines, baseline | 15,000 lines, candidate | 150,000 lines, baseline | 150,000 lines, candidate |
| --- | ---: | ---: | ---: | ---: |
| Deep jump to correct colors | 197 / 223 | 98 / 117 | 233 / 239 | 131 / 175 |
| Multiline comment above viewport | 156 / 166 | 54 / 54 | 351 / 384 | 100 / 121 |
| Undo restores colors | 137 / 138 | 57 / 90 | 172 / 179 | 117 / 144 |
| Two edits above viewport | 137 / 140 | 40 / 41 | 166 / 167 | 42 / 49 |

For completion, the active Java file is small and the second open buffer contributes about two distinct words per generated line. At 150,000 fixture lines, the EDT submission took 5.6 ms median while local ranking took 56 ms on a worker. The local popup painted in 76 ms median. It appeared with a definition request still pending. That request held the server transport queue for 107 ms median. The completion job waited 2.6 ms for a worker, the request round trip once dispatched took 0.41 ms, and the server reply reached component paint in 8.8 ms. The definition is deliberately held until the local popup and initial diagnostic are painted, so its delay depends on both.

The first diagnostic painted in 36 ms median and the report for the edited document painted in 28 ms. An empty report cleared the old warning in 28 ms. The same probe checked warning isolation on a buffer switch, restoration when switching back, and acceptance of a server snippet with its placeholder selection intact.

With 15,000 lines in the indexed buffer, local suggestions painted in 61 ms median. The fixed-peer round trip remained 0.41 ms. All six language-service probes passed. [Timing samples](performance/language-response-20261201/samples.json)

The existing typing probe recorded 150 measured edits per build in six pairs of fresh JVMs on the 150,000-line file. Edit-to-component paint was 1.81 ms median and 3.21 ms p95 on the baseline, and 1.63 ms median and 2.52 ms p95 on the candidate. This workload starts at the document edit and excludes keyboard delivery, physical display latency, and live server load. [Typing probe](../src/benchmark/java/shed/EditorWorkflowProbe.java)

## Reproduction

Build Shed with `make build`. Use a JAR built from `86719963e` as the comparison baseline and the current build as the candidate. The runner opens private Xvfb windows with disposable configuration and alternates the order of the paired syntax runs. The controlled language-server flow runs on the candidate.

```bash
python3 scripts/benchmark-language-response.py \
  --jdk /usr/lib/jvm/java-21-openjdk \
  --baseline /path/to/baseline.jar \
  --candidate target/shed-2.0.0.jar \
  --output target/language-response \
  --pairs 3
```

Syntax timings include the action, collection and validation of the target line’s installed spans against a fresh whole-file scan, and a synchronous component repaint. The full-scan oracle runs before the timed actions. The timing includes readiness polling and measures Swing component paint inside Xvfb. The fixed peer exercises the real editor and protocol paths with controlled replies. It supplies no estimate for a production server’s processing time.

## Verification

`make build` passed. The source-reviewed portable suite passed 812 tests, with six optional measurements skipped. The combined run reached the runner’s 180-second limit during Markdown rendering. The same 147 classes passed in three batches covering core tests, Markdown preview, and diagrams. The core batch enabled `--measure-lsp`, and the largest warm typing p95 across its six component workloads was 0.40 ms against a 16 ms budget.

The private-display runs covered all four syntax actions in each of 12 JVMs, completion and diagnostics in six JVMs, and typing in 12 JVMs. The first language probe exceeded the fixed peer’s message limit. The final probe builds the large index in a second open buffer and sends a small active Java document to the peer. Live third-party servers and the native desktop test suite were outside this verification run.
