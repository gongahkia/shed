#!/usr/bin/env bash
set -euo pipefail
python3 target/memory-startup-interaction/profile-final-baseline.py > target/memory-startup-interaction/profile-final-baseline.log
python3 target/memory-startup-interaction/profile-candidate.py > target/memory-startup-interaction/profile-candidate.log
python3 scripts/benchmark-source-optimizations.py --baseline target/memory-startup-interaction/baseline.jar --candidate target/shed-2.0.0.jar --jdk /usr/lib/jvm/java-21-openjdk --pairs 3 --samples 5 --output target/memory-startup-interaction/models
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 target/memory-startup-interaction/train-cds.py > target/memory-startup-interaction/training.log 2>&1
xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 target/memory-startup-interaction/verify-cds.py > target/memory-startup-interaction/verify-cache.log 2>&1
benchmark_archive=$(find target/memory-startup-interaction/automatic-cache-guard/shed/cds -maxdepth 1 -name '*.jsa' -type f -print -quit)
test -s "$benchmark_archive"
for benchmark_lines in 15000 150000; do
 xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 scripts/benchmark-editor-visual.py --baseline target/memory-startup-interaction/baseline.jar --candidate target/shed-2.0.0.jar --sublime target/thinkpad-optimization/comparator/sublime_text/sublime_text --jdk /usr/lib/jvm/java-21-openjdk --candidate-cds-archive "$benchmark_archive" --shed-launcher scripts/shed --fixture-lines "$benchmark_lines" --language java --runs 5 --output "target/memory-startup-interaction/startup-$benchmark_lines" > "target/memory-startup-interaction/startup-$benchmark_lines.log" 2>&1
 xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 target/memory-startup-interaction/run-typing.py "$benchmark_lines" > "target/memory-startup-interaction/typing-$benchmark_lines.log" 2>&1
 done
for benchmark_language in text java; do
 for benchmark_lines in 15000 150000; do
  xvfb-run -a -s '-screen 0 1440x900x24 -dpi 96 -nolisten tcp' python3 scripts/benchmark-editor-interaction.py --baseline target/memory-startup-interaction/baseline.jar --candidate target/shed-2.0.0.jar --sublime target/thinkpad-optimization/comparator/sublime_text/sublime_text --jdk /usr/lib/jvm/java-21-openjdk --pairs 3 --samples 12 --fixture-lines "$benchmark_lines" --language "$benchmark_language" --output "target/memory-startup-interaction/input-$benchmark_language-$benchmark_lines" > "target/memory-startup-interaction/input-$benchmark_language-$benchmark_lines.log" 2>&1
 done
 done
