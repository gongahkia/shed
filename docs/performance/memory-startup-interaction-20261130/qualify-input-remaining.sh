#!/usr/bin/env bash
set -euo pipefail
for benchmark_language in text java; do
 for benchmark_lines in 15000 150000; do
  if [[ "$benchmark_language" == text && "$benchmark_lines" == 15000 ]]; then continue; fi
  benchmark_suffix="final-$benchmark_language-$benchmark_lines"
  if [[ "$benchmark_language" == text ]]; then benchmark_suffix="final4-$benchmark_language-$benchmark_lines"; fi
  xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 scripts/benchmark-editor-interaction.py --baseline target/memory-startup-interaction/baseline.jar --candidate target/shed-2.0.0.jar --sublime target/thinkpad-optimization/comparator/sublime_text/sublime_text --jdk /usr/lib/jvm/java-21-openjdk --pairs 3 --samples 12 --fixture-lines "$benchmark_lines" --language "$benchmark_language" --output "target/memory-startup-interaction/input-$benchmark_suffix" > "target/memory-startup-interaction/input-$benchmark_suffix.log" 2>&1
 done
 done
