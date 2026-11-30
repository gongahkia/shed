#!/usr/bin/env python3
"""Paired undo and offscreen source-view benchmarks on native Java 21. No windows or platform emulation."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', required=True, type=Path)
    parser.add_argument('--candidate', required=True, type=Path)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--pairs', type=int, default=3)
    args = parser.parse_args()
    if not 1 <= args.pairs <= 10:
        parser.error('pairs must be 1..10')
    jars = {name: getattr(args, name).resolve(strict=True) for name in ['baseline', 'candidate']}
    jdk = args.jdk.resolve(strict=True)
    executable = '.exe' if os.name == 'nt' else ''
    if args.output.exists():
        parser.error('output must be new')
    output = args.output.absolute(); output.mkdir(parents=True)
    probe = ROOT / 'src/benchmark/java/shed/EditPathProbe.java'
    report = dict(os=platform.platform(), architecture=platform.machine(), jars={k: digest(v) for k, v in jars.items()},
                  probe_sha256=digest(probe), runner_sha256=digest(Path(__file__)), pairs=args.pairs, samples_per_operation=25,
                  boundary='trusted headless undo/offscreen view probe in disposable configuration; no OS sandbox, native GUI, model or PTY',
                  runs=[], exit=1, errors=[])
    try:
        with tempfile.TemporaryDirectory(prefix='shed-source-benchmark-') as temporary:
            base = Path(temporary)
            for pair in range(args.pairs):
                for label in (['baseline', 'candidate'] if pair % 2 == 0 else ['candidate', 'baseline']):
                    work = base / f'{pair}-{label}'; work.mkdir()
                    home = work / 'home'; home.mkdir()
                    for name in ['config', 'cache', 'data', 'state', 'runtime', 'tmp', 'classes', 'files']:
                        (work / name).mkdir()
                    env = {k: v for k, v in os.environ.items() if k not in ['JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH', 'DISPLAY', 'WAYLAND_DISPLAY', 'MAVEN_OPTS']}
                    env.update(HOME=str(home), USERPROFILE=str(home), APPDATA=str(work/'config'), LOCALAPPDATA=str(work/'data'),
                               XDG_CONFIG_HOME=str(work/'config'), XDG_CACHE_HOME=str(work/'cache'), XDG_DATA_HOME=str(work/'data'),
                               XDG_STATE_HOME=str(work/'state'), XDG_RUNTIME_DIR=str(work/'runtime'), TMPDIR=str(work/'tmp'), TEMP=str(work/'tmp'), TMP=str(work/'tmp'))
                    subprocess.run([str(jdk/f'bin/javac{executable}'), '-cp', str(jars[label]), '-d', str(work/'classes'), str(probe)],
                                   env=env, check=True, capture_output=True, text=True, timeout=90)
                    command = [str(jdk/f'bin/java{executable}'), '-Xms64m', '-Xmx1g', '-Djava.awt.headless=true', f'-Duser.home={home}',
                               f'-Djava.io.tmpdir={work/"tmp"}', f'-Djava.util.prefs.userRoot={work/"config/prefs"}', '-cp',
                               os.pathsep.join([str(work/'classes'), str(jars[label])]), 'shed.EditPathProbe']
                    load = os.getloadavg() if hasattr(os, 'getloadavg') else None
                    started = time.monotonic()
                    result = subprocess.run(command, env=env, cwd=work/'files', capture_output=True, text=True, timeout=240)
                    (output/f'{pair}-{label}.log').write_text(result.stdout+'\n'+result.stderr)
                    if result.returncode != 0:
                        raise RuntimeError(f'{label} pair {pair} exited {result.returncode}; see retained log')
                    row = dict(editor=label, pair=pair, load_before=load, elapsed_s=time.monotonic()-started, result=json.loads(result.stdout))
                    report['runs'].append(row)
                    print(label, pair, 'PASS', flush=True)
            operations = {sample['operation'] for run in report['runs'] for sample in run['result']['samples'] if 'checksum' in sample}
            if len(operations) != 6:
                raise RuntimeError('Expected six rendered pixel controls')
            for operation in operations:
                signatures = {sample['checksum'] for run in report['runs']
                              for sample in run['result']['samples'] if sample['operation'] == operation}
                if len(signatures) != 1:
                    raise RuntimeError(f'Rendered source pixels differ: {operation}')
            report['exit'] = 0
        report['fixture_removed'] = not base.exists()
    except Exception as error:
        report['errors'].append(str(error))
        raise
    finally:
        (output/'report.json').write_text(json.dumps(report, indent=2)+'\n')
    return report['exit']


if __name__ == '__main__':
    raise SystemExit(main())
