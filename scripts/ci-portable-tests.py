#!/usr/bin/env python3
"""Prepare Maven dependencies and run the reviewed test fixtures on Linux and macOS CI."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE_TESTS = (
    'SourceOptimizationTest,MarkdownHighlightTest,DocumentFormatPreservationTest,FileBufferTest,VersionedTextSnapshotTest,'
    'BoundedUndoManagerTest,LspLookupTest,SourceTextForegroundTest,SourcePlainViewTest,UnicodeEditingRegressionTest,IndicConjunctBoundaryTest'
)


def reviewed_batches():
    manifest = ROOT / 'src/test/resources/shed/portable-fixture-tests.properties'
    batches = {'core': [], 'preview': [], 'diagram': []}
    for line in manifest.read_text().splitlines():
        name, _ = line.split('=', 1)
        if name == 'MarkdownDiagramViewTest':
            group = 'diagram'
        elif name.startswith(('MarkdownPreview', 'MarkdownInlineImage', 'MarkdownGithub', 'MarkdownVideo', 'MarkdownGfm', 'MathJax')):
            group = 'preview'
        else:
            group = 'core'
        batches[group].append(name)
    return batches


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--release', action='store_true', help='Run every reviewed test class in bounded batches')
    parser.add_argument('--repository', type=Path, default=Path.home() / '.m2/repository')
    parser.add_argument('--output', type=Path, default=ROOT / 'target/reviewed-tests')
    args = parser.parse_args()
    baseline_control = os.environ.get('SHED_RENDER_BASELINE_CONTROL') == '1'
    if sys.platform == 'win32':
        parser.error('The reviewed fixture runner requires POSIX ownership and permissions')
    if args.release and baseline_control:
        parser.error('Release tests require the current checkout')
    repository = args.repository.resolve(strict=True)
    project = ROOT / 'target/performance-baseline' if baseline_control else ROOT
    version = subprocess.run(['mvn', '-version'], check=True, capture_output=True, text=True)
    lines = re.sub(r'\x1b\[[0-9;]*m', '', version.stdout).splitlines()
    maven = next((line.removeprefix('Maven home: ') for line in lines if line.startswith('Maven home: ')), None)
    if maven is None:
        raise SystemExit('Maven home could not be established')

    # the build skips test execution, so preload the provider selected dynamically by Surefire
    for artifact in ('org.apache.maven.surefire:surefire-junit-platform:3.2.5',
                     'org.junit.platform:junit-platform-launcher:1.10.2'):
        subprocess.run(['mvn', '-B', '-ntp', f'-Dmaven.repo.local={repository}',
                        'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:get',
                        '-Dartifact=' + artifact, '-Dtransitive=true'], cwd=ROOT, check=True)
    command = [sys.executable, str(project / 'scripts/run-portable-tests.py'), '--jdk', os.environ['JAVA_HOME'],
               '--maven', maven, '--repository', str(repository)]
    if not args.release:
        tests = 'SourceTextForegroundTest' if baseline_control else SOURCE_TESTS
        output = ROOT / ('target/baseline-render-correctness.json' if baseline_control else 'target/source-correctness.json')
        return subprocess.run([*command, '--output', str(output), '--tests', tests], cwd=project).returncode

    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    results = []
    for group, tests in reviewed_batches().items():
        if tests:
            results.append(subprocess.run([*command, '--output', str(output / f'{group}.json'),
                                           '--tests', ','.join(tests)], cwd=project).returncode)
    return int(any(results))


if __name__ == '__main__':
    sys.exit(main())
