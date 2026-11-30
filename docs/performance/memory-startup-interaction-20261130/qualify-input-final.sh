#!/usr/bin/env bash
set -euo pipefail
for benchmark_language in text java; do
 for benchmark_lines in 15000 150000; do
  xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 scripts/benchmark-editor-interaction.py --baseline target/memory-startup-interaction/baseline.jar --candidate target/shed-2.0.0.jar --sublime target/thinkpad-optimization/comparator/sublime_text/sublime_text --jdk /usr/lib/jvm/java-21-openjdk --pairs 3 --samples 12 --fixture-lines "$benchmark_lines" --language "$benchmark_language" --output "target/memory-startup-interaction/input-qualified-$benchmark_language-$benchmark_lines" > "target/memory-startup-interaction/input-qualified-$benchmark_language-$benchmark_lines.log" 2>&1
 done
 done
