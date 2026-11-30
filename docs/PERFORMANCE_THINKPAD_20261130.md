# ThinkPad performance measurements, 2026-11-30

The current packaged Shed passed all existing desktop-workflow and large-file model budgets in this run. This is a current-machine baseline, not proof of an isolated speedup or a comparison against another IDE.

## Method

- Ten sequential fresh JVM launches, each with fresh application configuration; 250 pooled measured edit and picker samples after the existing warmups. The original `benchmark-editor.py` and `EditorWorkflowProbe.java` were unchanged.
- Original 1,380,000-byte, 20,000-line fixture, 50,000 picker paths, 64–512 MiB heap, zero language servers and no user extensions. Build/checks and the model benchmark did not run concurrently with the desktop benchmark.
- Intel i7-1355U ThinkPad, approximately 15.3 GiB RAM, Linux/Omarchy; private Xvfb display, 1440×900×24 at 96 DPI. Fresh native home/config/temp and explicit JVM home/temp/preferences paths. No personal desktop windows, shell startup files or history used. This trusted text-only benchmark is not a qualified arbitrary-process confinement backend.
- Filesystem/font caches were not purged; unrelated host activity was not stopped. Load averages before/after are in `context.json`. Results exclude physical input/compositor/display latency. RSS covers the JVM process, excluding the Xvfb server; this fixture starts no language servers.
- Benchmark exit codes were both zero, disposable outer fixtures were removed, and no budgets were changed.

## Desktop workflow results

The historical comparison is the November 13 Mac record. Probe hash, fixture and heap limits match exactly; hardware, OS/display/font paths, Java runtime and code differ. No historical JAR was available for a same-machine paired run. Historical startup/memory use three samples; current uses ten, so their p95 values are maxima rather than well-established tail estimates.

| Measurement | Recorded Mac median / p95 | Current ThinkPad median / p95 | Current p95 budget |
| --- | ---: | ---: | ---: |
| Window visible (ms) | 1680.96 / 1819.69 | 973.49 / 1302.93 | 2000 |
| Source painted (ms) | 2267.96 / 2493.69 | 1171.49 / 1503.93 | 3000 |
| Full workbench ready (ms) | 7554.96 / 11968.69 | 1185.49 / 1525.93 | 10000 |
| Edit → completed paint (ms) | 2.69 / 4.17 | 2.28 / 4.15 | 16 |
| Rank 50,000 paths (ms) | 18.51 / 22.27 | 8.47 / 10.77 | 50 |
| Resident memory (MiB) | 502.36 / 504.04 | 222.27 / 239.61 | 768 |
| Used Java heap (MiB) | 26.94 / 48.16 | 37.21 / 73.89 | 384 |

The observed startup/RSS/picker numbers are lower; edit-to-paint p95 is essentially unchanged (4.15 versus 4.17 ms). Used Java heap is higher (median 37.21 versus 26.94 MiB), despite lower resident memory. These measurements do not isolate causes or establish performance with language servers or real agent visualization active.

## 500,000-line model benchmark

25 samples, 10,893,841 characters, same fixture dimensions as the retained older measurement. This is model/background computation, not completed UI painting or observed concurrent convergence. The older source revision is unavailable locally, so unchanged implementation equivalence could not be checked; the historical values below are context only.

| p95 measurement | Older recorded run (ms) | Current (ms) | Existing budget (ms) |
| --- | ---: | ---: | ---: |
| Model edit | 1.368 | 0.106 | 16 |
| Model caret mapping | 6.623 | 1.291 | 16 |
| Deferred computation maximum | 562.607 | 68.105 | 250 |

## Evidence and reproduction

- [Raw desktop workflow](performance/thinkpad-20261130/workflow.json), [environment and cleanup](performance/thinkpad-20261130/context.json), [raw runner log](performance/thinkpad-20261130/runner.log), [model results](performance/thinkpad-20261130/model.json), [comparison and source identity](performance/thinkpad-20261130/comparison.json).
- [Historical desktop reference](performance/markdown-tranche1/legacy-desktop.json), [historical model output](performance/large-editing-ea9ac59b.txt).
- Reproduction wrappers and the interactive comparison are retained under `target/performance-thinkpad-20261130/`: `run.py`, `run-model.py`, `comparison.html`. They invoke the existing project benchmarks with explicit disposable environments. Installations must provide Java 21, Python 3, Xvfb, xauth and `ps`.
- Prebuilt JAR SHA-256: `b04efa89cfb839d8ed2d266291a0849f994e2778da7772c81d0ecf0b9d8adc81`.
- Source HEAD at measurement: `bb257d86e867b4a24b38a741f78c37badc626728`.

No product code was modified. A paired artifact comparison on the same machine and a separate live-compositor run would be needed to attribute improvements or qualify real desktop input/scroll smoothness. Other IDEs and agent-visualization overhead were not measured here.
