# Source allocation and lexical checkpoint qualification

The later [lexical allocation refinement](PERFORMANCE_LEXICAL_ALLOCATION_REFINEMENT.md) measures another reduction against this optimized baseline, including its mixed latency results. This report retains the original round's measurements.

The three requested changes are implemented: less copying during file loading, reusable code lexical checkpoints, and fewer temporary completion-index counters. Paired measurements show substantially lower allocation and warm deep-highlighting work on all tested platforms. They **do not establish a universal startup or typing speedup**: the first deep scan regressed on hosted runners, and the larger local typing sample was slightly slower. Installer expansion remains deferred pending acceptance of these tradeoffs.

## Implementation

- `FileBuffer` uses the Swing root element's existing line count rather than flattening and splitting the file. It reuses an identical snapshot string for the saved baseline after validating it against the document.
- `TextFileCodec` scans line endings once and uses the ASCII decoding path only after validating every byte. Unicode, malformed UTF-8, BOM, newline and save-byte behavior retain their existing contracts.
- `VersionedTextSnapshot` weakly remembers an already materialized immutable string. Historical snapshots do not strongly retain an additional flattened copy.
- `GrammarHighlightService` generalizes the existing Markdown checkpoint mechanism to other supported code grammars. State remains revision checked and cancellation aware; unchanged suffixes are reused only after lexical state reconverges. Source/token lists are not retained in the checkpoint metadata. There are at most eight UI caches, with at most 1,024 checkpoint entries per cache. HTML retains its existing whole-snapshot path.
- Full completion builds use mutable worker-owned counters, then publish immutable word statistics. Above 4,096 distinct words, construction falls back to the previous strategy to bound temporary overhead. Small-edit incremental updates and ranking remain unchanged.

## Method and source identity

Baseline: `3962beb6f946e74c4437dd5c55d1526233c2d0ba`. Final local candidate: `4558efd5e` (product code finalized in `191f73616`). CI candidate: `cce9798b45ff86adf4aaa288f1deb073fa33722c`. Product sources, scripts and performance workflow match between local and CI heads. The isolated benchmark branch alone removes the ordinary packaging/publishing workflow; **that deletion must not be merged into main**. No default-branch release rollout or installer expansion was performed.

The headless allocation runner alternates three fresh JVM pairs, with five samples per ordinary operation per JVM (15 per revision). Cold deep scans have only three samples per revision. Both revisions use native Java 21, 64 MiB initial/1 GiB maximum heap and disposable configuration. Fixtures include approximately 1/10 MiB ASCII, Unicode and CRLF files; Unicode encoded byte sizes are larger than their nominal character target. Completion probes use repeated and 150,001-distinct-word inputs. Token output is checked against the stateless lexer outside timing; completion counts/checksums are compared across all processes; BOM/newline save bytes are checked.

Allocated bytes are **current-thread cumulative allocations**, not peak memory or whole-process allocation. Retained Java heap is sampled after explicit GC outside the timed region; it is a different measurement from native proportional set size (PSS). The first lexical request includes execution of the new checkpoint path before it is warm. Background filesystem caches were not purged. Shared CI hosts and this working ThinkPad are noisy environments. Medians are measured observations, not proof of statistical significance; three/five-process p95 values are effectively maxima.

## Native platform results

These are paired comparisons within each environment, not a ranking of operating systems. Actual runner reports identify Linux x86-64, Windows Server 2025 x86-64, and macOS 15.8.2 ARM64. They do not qualify Intel macOS or ARM64 Windows/Linux.

| Environment | 10 MiB ASCII load median, before → after | Allocated MiB, before → after | Warm deep code highlighting median, before → after |
| --- | ---: | ---: | ---: |
| ThinkPad / Linux | 364.93 → 301.99 ms | 248.33 → 130.04 | 50.53 → 0.40 ms |
| Hosted Linux x86-64 | 232.91 → 174.50 ms | 248.33 → 130.04 | 25.81 → 0.62 ms |
| Hosted macOS ARM64 | 321.87 → 270.57 ms | 248.33 → 130.04 | 44.57 → 0.51 ms |
| Hosted Windows x86-64 | 194.83 → 167.36 ms | 248.33 → 130.04 | 19.69 → 0.45 ms |

ASCII allocation fell about 48% everywhere. Unicode allocation fell from approximately 695–698 to 456 MiB (about 34–35%); CRLF fell from approximately 269 to 140 MiB (about 48%). On the ThinkPad, retained ASCII model heap fell from 68.51 to 58.49 MiB, Unicode from 97.86 to 77.68 MiB, and CRLF from 78.12 to 68.11 MiB. Detailed 1 MiB results, times, p95 and every raw sample are retained rather than omitted from the evidence.

Warm deep highlighting allocated about 0.056 MiB instead of 28.35 MiB. After an ordinary prefix edit, medians were 0.24/0.30/0.41/0.29 ms on ThinkPad/Linux CI/macOS/Windows, respectively. An edit that opens a comment through the rest of the file requires rescanning that suffix; it cannot safely reuse the old lexical state.

The cold scan remains a tradeoff:

| Environment | First deep request median, before → after |
| --- | ---: |
| ThinkPad | 155.67 → 66.58 ms |
| Hosted Linux | 68.11 → 112.45 ms |
| Hosted macOS | 104.58 → 107.43 ms |
| Hosted Windows | 51.59 → 70.79 ms |

Cold allocation fell from about 28.49 to 7.55 MiB, but that does not offset the observed time regression for every usage pattern. The three cold samples are insufficient to isolate JIT, checkpoint maintenance, source-reader and scheduling costs. Further profiling of this path is appropriate before claiming all-platform latency improvement.

Repeated-word completion builds allocated 55.31 → 38.15 MiB (31% less) on every platform. Median times were 66.66 → 39.83 ms on ThinkPad, 38.41 → 32.70 ms on Linux CI, 63.11 → 47.34 ms on macOS, and 26.98 → 24.86 ms on Windows. Diverse input allocated **28.32 → 28.51 MiB**, a bounded approximately 0.19 MiB overhead. Diverse build times were essentially unchanged on Linux CI (28.48 → 28.56 ms) and slightly worse on Windows (17.48 → 18.17 ms); the large local timing improvement on this mostly unchanged fallback path should not be attributed solely to this patch.

## ThinkPad GUI and typing

Private Xvfb only; no windows were opened on the user's desktop. The final GUI/typing/model measurements ran serially after all builds/tests, with the same final JAR hashes. Earlier pilot timings that overlapped builds were excluded.

Five alternating launches per editor, independent fresh profiles, 150,000-line / 10,949,948-byte Java fixture, same source-marker pixel detector as the previous report, no AppCDS:

| Measurement | Previous Shed | Candidate Shed | Sublime 4215 |
| --- | ---: | ---: | ---: |
| First verified source glyphs, median ms | 1,229.29 | 1,185.26 | 3,329.13 |
| Window mapped, median ms | 751.73 | 721.96 | 232.87 |
| PSS ~1 s after verified glyphs, median MiB | 398.66 | 290.65 | 194.85 |
| Summed RSS ~1 s after verified glyphs, median MiB | 411.62 | 303.58 | 245.37 |

PSS fell about 27%, while remaining about 49% above Sublime in this sample. Correction: the runner waits one second after source glyphs before sampling memory; the previous table/chart labeled this as memory at verified glyphs. It is neither steady-state nor peak memory. The saved frame was captured at glyph readiness, before that memory sample; the captured Shed frame still has pending syntax colors while Sublime's capture has colors and a minimap. Therefore the source-glyph readiness number **is not equivalent syntax readiness or evidence Shed beats Sublime overall**. Sublime still maps its window much earlier. These comparisons use different default fonts/rendering and no configured live language server. Captures are retained for inspection.

The unchanged typing/paint probe used six alternating fresh JVM pairs per size and 150 measured one-character insert/completed-source-paint samples per revision. It excludes physical keyboard delivery, compositor/GPU presentation and the restoration edit.

| Fixture | Previous p50 / p95 ms | Candidate p50 / p95 ms |
| --- | ---: | ---: |
| ~1.04 MiB / 15,000 lines | 6.11 / 21.17 | 5.08 / 13.64 |
| ~10.44 MiB / 150,000 lines | 2.88 / 6.49 | 3.18 / 7.11 |

Both candidate p95 values are below the existing 16 ms budget. The larger sample is slightly slower, including its picker p95 (11.55 → 12.17 ms). The 1 MiB source-ready median also regressed (953 → 1,245 ms); host load varied considerably and these data do not demonstrate a startup improvement. Zero language servers were running, although the existing attempted Java-server startup failed in both revisions and contributes to opening overhead. There is no qualified comparable Sublime typing result.

The existing 500,000-line convergence benchmark ran two alternating pairs: candidate p95 convergence 36.17 / 34.40 ms, baseline 46.04 / 66.22 ms. All four passed the unchanged budget; completion construction was the maximum operation. A separate legacy source probe verified all 24 built-in file types against its stateless viewport oracle and loaded 1/10/50/100 MiB controls. Candidate 50/100 MiB medians were 174.53/316.86 ms versus baseline 196.08/387.71 ms. Those last controls run in blocks with three samples and use the existing **bounded read-only mode**, not fully editable large buffers, so speedup attribution is limited.

## Correctness and limitations

- Final full reviewed local suite: **788 total, 781 passed, seven optional measurements skipped, zero failures/errors**. `make build` passed afterward. The skipped measurements cover glyph, gutter, LSP-definition performance, Markdown audit and workspace metadata/navigation/status measurements; they are listed in the retained log.
- Six new regression tests cover encoding/save bytes, malformed input, empty/trailing line counts, snapshot reuse and external document reconciliation, completion counts/offsets and fallback, every checkpoint-supported grammar under randomized edits, revision changes, cancellation, Unicode long lines/chunk boundaries, safe suffix reuse and unclosed-comment invalidation.
- Actual Swing qualification scrolled a 150,000-line Java file near the bottom, checked keyword color, inserted an unclosed comment at the beginning, checked comment color, undid it, and checked keyword color plus exact original content. It passed and cleaned up its private fixture.
- [Native GitHub run](https://github.com/gongahkia/shed/actions/runs/46367763306): all three builds and correctness-checking model probes passed. Linux and macOS additionally passed 36 reviewed JUnit tests each. The reviewed fixture runner does not support Windows; that JUnit step was explicitly skipped there. Windows passed the independent model, token-oracle, completion-checksum and encoding-save checks, **not the full test suite or GUI qualification**.
- Intel macOS, Windows/Linux ARM64 GUI behavior, real compositor input/scroll latency, sustained memory, and configured-LSP sessions remain unqualified. Existing animation behavior was covered by the reviewed suite; no new live animation tour was required.

## Reproduction and evidence

[Raw data, source/JAR hashes and excluded-attempt notes](performance/source-optimization-round2-20261130/metadata.json), [recomputed summaries](performance/source-optimization-round2-20261130/summary.json), [full reviewed log](performance/source-optimization-round2-20261130/reviewed-suite.json.gz), and the comparison chart are retained together. The baseline JAR must be preserved externally or rebuilt from the baseline commit; binaries are not committed.

```sh
python3 scripts/benchmark-source-optimizations.py \
  --baseline /path/to/baseline.jar --candidate target/shed-2.0.0.jar \
  --jdk /path/to/jdk21 --pairs 3 --samples 5 --output target/new-source-run
python3 scripts/run-portable-tests.py --jdk /path/to/jdk21 \
  --maven /path/to/maven-home --repository /path/to/maven-repository \
  --output /tmp/new-reviewed-suite.json
python3 docs/performance/source-optimization-round2-20261130/summarize.py
```

The optional native GUI/typing/control wrappers are retained as experiment recipes. They contain this machine's explicit paths; copy them into a new target directory beside a preserved `baseline.jar` and review their paths before reuse. GUI recipes require a private Xvfb. The reusable source benchmark and native CI workflow do not depend on those machine-specific wrappers.

Failed CI setup attempts are retained by run ID in metadata: a short-SHA checkout error, direct-test invocation rejected by the fixture gate, and a missing dynamically selected Surefire provider in the offline cache. These were harness failures; the final workflow preloads its provider and uses the reviewed runner without weakening the gate. No failed or interrupted pilot was silently incorporated into the qualified measurements.
