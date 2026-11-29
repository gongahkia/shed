#!/usr/bin/env python3
"""Benchmark the packaged Swing Markdown preview offscreen; no desktop window or remote resources."""
import argparse
import json
from pathlib import Path
import statistics
import subprocess
import sys
import time

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--jar', required=True, type=Path)
    parser.add_argument('--baseline-jar', type=Path, help='Optional preserved pre-change JAR')
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    jdk, jar = args.jdk.resolve(strict=True), args.jar.resolve(strict=True)
    output = args.output.absolute()
    output.mkdir(parents=True, exist_ok=False)
    fixture = Fixture()
    report = {'headless': True, 'native_windows': False, 'samples_per_case': 3, 'runs': []}
    try:
        fixture.validate()
        classes = fixture.run_root / 'classes'
        classes.mkdir()
        source = ROOT / 'src/benchmark/java/shed/MarkdownPreviewSpeedProbe.java'
        subprocess.run([str(jdk / 'bin/javac'), '-cp', str(jar), '-d', str(classes), str(source)],
                       env=fixture.env, check=True, timeout=30, capture_output=True, text=True)
        runs = [('current', jar, ['prepared'])]
        if args.baseline_jar:
            runs.append(('baseline', args.baseline_jar.resolve(strict=True), []))
        for label, artifact, mode in runs:
            command = [str(jdk / 'bin/java'), '-Xmx512m', '-Djava.awt.headless=true',
                       f'-Duser.home={fixture.env["HOME"]}', f'-Djava.io.tmpdir={fixture.env["TMPDIR"]}',
                       '-cp', str(classes) + ':' + str(artifact), 'shed.MarkdownPreviewSpeedProbe', *mode]
            start = time.monotonic()
            result = subprocess.run(command, env=fixture.env, stdin=subprocess.DEVNULL,
                                    capture_output=True, text=True, timeout=180)
            (output / (label + '.jsonl')).write_text(result.stdout)
            (output / (label + '.stderr')).write_text(result.stderr)
            rows = [json.loads(line) for line in result.stdout.splitlines() if line.startswith('{')]
            cases = []
            for kind, size in sorted({(row['kind'], row['chars']) for row in rows}):
                values = [row for row in rows if row['kind'] == kind and row['chars'] == size]
                cases.append({'kind': kind, 'chars': size, 'samples': len(values),
                              **{key: {'median': statistics.median(row[key] for row in values),
                                       'max': max(row[key] for row in values)}
                                 for key in ('render_ms', 'parse_ms', 'install_ms', 'layout_paint_ms')}})
            report['runs'].append({'label': label, 'jar_sha256': digest(artifact), 'probe_sha256': digest(source),
                                   'command': command, 'exit': result.returncode, 'elapsed_s': time.monotonic() - start,
                                   'cases': cases})
            if result.returncode != 0 or len(rows) != 36:
                raise RuntimeError(f'{label} benchmark incomplete: exit={result.returncode}, rows={len(rows)}')
        report['exit'] = 0
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        report.update(exit=1, error=str(error))
    finally:
        fixture.close()
        report['fixture_removed'] = not fixture.root.exists()
        (output / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
    print('Preview benchmark:', report['exit'], output / 'report.json')
    return report['exit']


if __name__ == '__main__':
    raise SystemExit(main())
