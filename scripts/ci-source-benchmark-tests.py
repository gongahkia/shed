#!/usr/bin/env python3
"""Use the existing reviewed fixture runner in ephemeral Linux/macOS CI; no test-gate override."""
import os
from pathlib import Path
import re
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
baseline_control = os.environ.get('SHED_RENDER_BASELINE_CONTROL') == '1'
project = root/'target/performance-baseline' if baseline_control else root
if sys.platform == 'win32':
    raise SystemExit('Windows reviewed-fixture support is not qualified; use the standalone invariant probe')
version = subprocess.run(['mvn', '-version'], check=True, capture_output=True, text=True)
lines = re.sub(r'\x1b\[[0-9;]*m', '', version.stdout).splitlines()
maven = next((line[len('Maven home: '):] for line in lines if line.startswith('Maven home: ')), None)
if maven is None:
    raise SystemExit('Maven home could not be established')
# the build skips test execution, so preload the provider selected dynamically by Surefire
for artifact in ['org.apache.maven.surefire:surefire-junit-platform:3.2.5',
                 'org.junit.platform:junit-platform-launcher:1.10.2']:
    subprocess.run(['mvn', '-B', '-ntp', 'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:get',
                    '-Dartifact=' + artifact, '-Dtransitive=true'], cwd=root, check=True)
tests = ('SourceTextForegroundTest' if baseline_control else
         'SourceOptimizationTest,MarkdownHighlightTest,DocumentFormatPreservationTest,FileBufferTest,VersionedTextSnapshotTest,'
         'BoundedUndoManagerTest,LspLookupTest,SourceTextForegroundTest,SourcePlainViewTest,UnicodeEditingRegressionTest,IndicConjunctBoundaryTest')
command = [sys.executable, str(project/'scripts/run-portable-tests.py'), '--jdk', os.environ['JAVA_HOME'],
           '--maven', maven, '--repository', str(Path.home()/'.m2/repository'),
           '--output', str(root/('target/baseline-render-correctness.json' if baseline_control else 'target/source-correctness.json')),
           '--tests', tests]
raise SystemExit(subprocess.run(command, cwd=project).returncode)
