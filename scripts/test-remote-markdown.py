#!/usr/bin/env python3
"""Explicit live-HTTPS README badge smoke against the packaged JAR; no desktop window."""
import argparse
import json
from pathlib import Path
import subprocess
import sys

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--jar', type=Path, default=ROOT / 'target/shed-2.0.0.jar')
    parser.add_argument('--output', required=True, type=Path, help='New output directory for report and live capture')
    args = parser.parse_args()
    jar, jdk = args.jar.resolve(strict=True), args.jdk.resolve(strict=True)
    output = args.output.absolute()
    output.mkdir(parents=True, exist_ok=False)
    fixture = Fixture()
    report = {'headless': True, 'live_https': True, 'jar_sha256': digest(jar), 'readme_sha256': digest(ROOT / 'README.md'), 'exit': 1}
    try:
        fixture.validate()
        classes = fixture.run_root / 'classes'
        classes.mkdir()
        source = ROOT / 'src/benchmark/java/shed/MarkdownRemoteImageSmoke.java'
        report['probe_sha256'] = digest(source)
        subprocess.run([str(jdk / 'bin/javac'), '-cp', str(jar), '-d', str(classes), str(source)],
                       env=fixture.env, check=True, timeout=30, capture_output=True, text=True)
        command = [str(jdk / 'bin/java'), '-Xmx512m', '-Djava.awt.headless=true',
                   f'-Duser.home={fixture.env["HOME"]}', f'-Djava.io.tmpdir={fixture.env["TMPDIR"]}',
                   '-cp', str(classes) + ':' + str(jar), 'shed.MarkdownRemoteImageSmoke', str(output / 'loaded.png'), str(ROOT / 'README.md')]
        result = subprocess.run(command, env=fixture.env, stdin=subprocess.DEVNULL, capture_output=True,
                                text=True, timeout=60)
        report.update(command=command, stdout=result.stdout, stderr=result.stderr,
                      exit=0 if result.returncode == 0 and 'SMOKE_PASS' in result.stdout.splitlines() else 1)
    except (OSError, subprocess.SubprocessError) as error:
        report['error'] = str(error)
    finally:
        fixture.close()
        report['fixture_removed'] = not fixture.root.exists()
        (output / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
    print('Remote Markdown images:', report['exit'], output / 'report.json')
    return report['exit']


if __name__ == '__main__':
    raise SystemExit(main())
