# Lexical scan allocation refinement

This follow-up removes avoidable per-line allocations from the existing checkpoint scanner. It reduces first-deep-scan allocation by approximately 91% on all four measured environments. Latency results are mixed; it does not establish an all-platform speedup or resolve the earlier cold-scan regression.

## Evidence and change

A baseline Java Flight Recorder profile of 30 cold-cache scans of a 150,000-line Java snapshot identified `Integer.valueOf` at the suffix-map removal and `ArrayList.iterator` at the empty per-line token traversal. The sampled weights attributed about 73 MiB and 10 MiB respectively to those stacks across the recording. Sampling weights are not exact allocation totals. The retained [profile summary](performance/source-allocation-refinement-20261130/profile-summary.json) includes the stacks and execution samples.

The scanner now avoids removing a key from an empty suffix map and uses indexed access for its worker-owned token list. Lexical rules, suffix-state validation, cancellation, revision checks, checkpoint bounds, Unicode behavior and colors are unchanged. Existing randomized edit, cancellation, suffix reconvergence, unclosed-comment and long-line tests exercise these paths; no test expectations were weakened.

## Paired native measurements

Baseline is the preceding optimized build: local source `a644d2434`, native CI source `cce9798b4`. Candidate product change is `808a56e4a`; native CI candidate `adb11cd19`. Both revisions in these runs already have lexical checkpoints. These figures must not be compared as OS rankings or mixed with earlier unpaired host timings.

Same source benchmark, native Java 21, three alternating fresh JVM pairs and five samples per ordinary operation. Each JVM measures one first-deep request, so cold medians have only three samples per revision. The 150,000-line lexer fixture is 10,050,000 ASCII characters. Baseline/candidate tokens match the stateless oracle; completion checksums and encoding/save checks also pass. Local builds/tests finished before measurement; GUI qualification used a private Xvfb.

| Environment | First deep allocation MiB, before → after | First deep median ms, before → after | Warm deep median ms, before → after |
| --- | ---: | ---: | ---: |
| ThinkPad Linux x86-64 | 7.549 → 0.684 | 205.56 → 162.61 | 0.603 → 0.588 |
| Hosted Linux x86-64 | 7.549 → 0.683 | 84.92 → 85.42 | 0.402 → 0.536 |
| Hosted macOS ARM64 | 7.550 → 0.684 | 112.96 → 103.71 | 0.451 → 0.425 |
| Hosted Windows x86-64 | 7.556 → 0.690 | 132.46 → 145.68 | 0.855 → 0.956 |

Allocation is cumulative current-thread allocated bytes, not resident memory. Warm allocation changed from 0.0564 to 0.0535 MiB; ordinary prefix-edit allocation from 0.0451 to 0.0422 MiB. Linux/Windows warm timings and Windows cold timings regressed in this sample. The large variability across runs and only three cold observations limit latency attribution. There is no claim of reduced physical typing lag, startup time or whole-app memory from this refinement. Those GUI benchmarks were not rerun because the patch changes only scanner bookkeeping; the previous report's measurements remain historical rather than current qualifications.

## Verification and reproduction

- Focused reviewed suite: 18 passed, no failures/errors/skips.
- Full reviewed suite: 788 total, 781 passed, seven existing optional measurements skipped, no failures/errors. Build and diff checks passed.
- Actual Swing deep-scroll, unclosed-comment insertion and undo restored both expected colors and exact source content. Fixture cleanup passed; no live desktop windows were opened.
- [Native CI run](https://github.com/gongahkia/shed/actions/runs/46369779500): all three build/model jobs passed. Linux/macOS each additionally passed 36 reviewed tests. Windows still lacks the reviewed JUnit fixture runner, so that step was skipped; its standalone token-oracle, completion and encoding/save checks passed.

[Raw reports, source/JAR identity and full reviewed log](performance/source-allocation-refinement-20261130/metadata.json) are retained alongside the sampled profile and [summary](performance/source-allocation-refinement-20261130/summary.json). Reuse `scripts/benchmark-source-optimizations.py` with a preserved preceding JAR, `--pairs 3 --samples 5`, and a new output directory as documented in [the preceding report](PERFORMANCE_SOURCE_OPTIMIZATIONS.md). The archived profiling recipe uses this machine's explicit paths and requires review before reuse.

The benchmark branch still disables ordinary packaging/publication and has its baseline pinned to the preceding optimized CI commit. Do not merge that branch's publishing-workflow deletion into main. Installer expansion and release rollout remain deferred. Further latency work should profile first-request compilation and state-only scanning rather than treating the allocation reduction as proof that those costs improved.
