#!/usr/bin/env bash
set -euo pipefail
benchmark_archive=$(find target/sublime-current/automatic-cache-guard/shed/cds -maxdepth 1 -name '*.jsa' -type f -print -quit)
test -s "$benchmark_archive"
for benchmark_lines in 15000 150000; do
 xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 scripts/benchmark-editor-visual.py --baseline target/sublime-current/baseline.jar --candidate target/shed-2.0.0.jar --sublime target/thinkpad-optimization/comparator/sublime_text/sublime_text --jdk /usr/lib/jvm/java-21-openjdk --candidate-cds-archive "$benchmark_archive" --shed-launcher scripts/shed --fixture-lines "$benchmark_lines" --language java --runs 5 --output "target/sublime-current/visual-$benchmark_lines" > "target/sublime-current/visual-$benchmark_lines.log" 2>&1
 done
for benchmark_lines in 15000 150000; do
 xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 target/sublime-current/run-typing.py "$benchmark_lines" > "target/sublime-current/typing-$benchmark_lines.log" 2>&1
 done
