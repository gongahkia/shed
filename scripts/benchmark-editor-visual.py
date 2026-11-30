#!/usr/bin/env python3
"""Opt-in common X11 source-paint benchmark for Shed and portable Sublime Text. Run inside xvfb-run."""
import argparse
from difflib import SequenceMatcher
import hashlib
import json
import math
import os
from pathlib import Path
import signal
import shutil
import subprocess
import sys
import time

sys.dont_write_bytecode = True
from native_fixture import Fixture
from PIL import ImageChops, ImageGrab, ImageStat, ImageOps

ROOT = Path(__file__).resolve().parents[1]
MARKER = 'VISUALBENCHMARKREADY'


def owned_processes(group, fixture_root, helper_directory=None):
    rows = subprocess.check_output(['ps', '-eo', 'pid=,pgid=,rss='], text=True)
    owned = []
    for row in rows.splitlines():
        if not row.strip(): continue
        pid, pgid, rss = map(int, row.split())
        try:
            command = Path(f'/proc/{pid}/cmdline').read_bytes()
            if not command: continue
            if Path(f'/proc/{pid}').stat().st_uid != os.getuid(): continue
            detached_helper = helper_directory is not None and str(fixture_root).encode() + b'/' in command and Path(os.readlink(f'/proc/{pid}/exe')).parent == helper_directory
            if pgid == group or detached_helper:
                owned.append((pid, rss))
        except (FileNotFoundError, PermissionError, ProcessLookupError): pass
    return owned


def process_memory(group, fixture_root, helper_directory=None):
    owned = owned_processes(group, fixture_root, helper_directory)
    pss = []
    for pid, _ in owned:
        try:
            lines = Path(f'/proc/{pid}/smaps_rollup').read_text().splitlines()
            pss.append(int(next(line.split()[1] for line in lines if line.startswith('Pss:'))))
        except (OSError, StopIteration):
            return {'processes': len(owned), 'rss_sum_mib': sum(rss for _, rss in owned) / 1024, 'pss_mib': None}
    return {'processes': len(owned), 'rss_sum_mib': sum(rss for _, rss in owned) / 1024, 'pss_mib': sum(pss) / 1024}


def source_pixels_ready(image, template):
    normalized = ImageOps.autocontrast(image.convert('L'))
    return max(ImageStat.Stat(ImageChops.difference(normalized, template)).mean) < 5


def window_geometry_ready(window, env):
    result = subprocess.run(['xdotool', 'getwindowgeometry', '--shell', window], env=env, capture_output=True, text=True, check=True)
    geometry = dict(line.split('=', 1) for line in result.stdout.splitlines() if '=' in line)
    if all(geometry.get(key) == value for key, value in {'X': '0', 'Y': '0', 'WIDTH': '1120', 'HEIGHT': '760'}.items()):
        return True
    # delayed application layout can override the first resize/move after window mapping
    subprocess.run(['xdotool', 'windowsize', window, '1120', '760', 'windowmove', window, '0', '0'], env=env, check=True, capture_output=True)
    return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', required=True, type=Path)
    parser.add_argument('--candidate', required=True, type=Path)
    parser.add_argument('--sublime', required=True, type=Path)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--candidate-cds-archive', type=Path, help='Also measure the candidate with an already trained AppCDS archive')
    parser.add_argument('--shed-launcher', type=Path, help='Use this launcher for all Shed variants, including Java selection and automatic cache selection')
    parser.add_argument('--fixture-lines', type=int, default=20000)
    parser.add_argument('--language', choices=['text', 'java'], default='text')
    parser.add_argument('--runs', type=int, default=5)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    if args.runs < 1 or args.runs > 20:
        parser.error('runs must be between 1 and 20')
    if not 1000 <= args.fixture_lines <= 2000000:
        parser.error('fixture-lines must be between 1000 and 2000000')
    if not os.environ.get('DISPLAY'):
        parser.error('requires a private X11 display, such as xvfb-run')
    output = args.output.absolute(); output.mkdir(parents=True, exist_ok=False)
    paths = {name: getattr(args, name).resolve(strict=True) for name in ['baseline', 'candidate', 'sublime']}
    archive = args.candidate_cds_archive.resolve(strict=True) if args.candidate_cds_archive else None
    if archive:
        paths['candidate-cds'] = paths['candidate']
    templates = {}; observations = []
    report = {'benchmark_script_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(), 'method': 'fresh profile per launch, common first verified source pixels; memory sampled after a further one-second wait; 20 ms requested polling, captures and scheduling add overhead; no OS cache purge', 'runs': observations, 'artifacts': {name: hashlib.sha256(path.read_bytes()).hexdigest() for name, path in paths.items()}, 'errors': [], 'exit': 1}
    if archive:
        report['cds_archive'] = {'path': str(archive), 'sha256': hashlib.sha256(archive.read_bytes()).hexdigest(), 'bytes': archive.stat().st_size}
    if args.shed_launcher:
        report['launcher'] = {'path': str(args.shed_launcher.resolve(strict=True)), 'sha256': hashlib.sha256(args.shed_launcher.read_bytes()).hexdigest(), 'cache_helper_sha256': hashlib.sha256((ROOT / 'scripts/shed-cds.sh').read_bytes()).hexdigest()}

    def run(name, calibration=False):
        fixture = Fixture(); process = None
        helper_directory = paths["sublime"].parent if name == "sublime" else None
        try:
            fixture.validate(); env = dict(fixture.env)
            for key in ['DISPLAY', 'XAUTHORITY']:
                if key in os.environ: env[key] = os.environ[key]
            home = fixture.run_root / 'home'; config = home / '.shed'; config.mkdir()
            (config / 'config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
            line = ('class Widget%06d { String value = \"text\"; int count = 42; } // comment\n' if args.language == 'java' else 'line %06d alpha beta gamma delta epsilon zeta eta theta iota kappa\n')
            source = MARKER + '\n' + ''.join(line % i for i in range(args.fixture_lines - 1))
            report['fixture'] = {'bytes': len(source.encode()), 'lines': args.fixture_lines, 'language': args.language, 'sha256': hashlib.sha256(source.encode()).hexdigest()}
            document = fixture.run_root / ('work/visual-benchmark.' + ('java' if args.language == 'java' else 'txt')); document.write_text(source)
            if name == 'sublime':
                command = [str(paths[name]), '--stay', '--multiinstance', '--new-window', str(document)]
            else:
                cds = ['-Xshare:auto', f'-XX:SharedArchiveFile={archive}'] if name == 'candidate-cds' else []
                command = [str(args.jdk / 'bin/java'), '-Xms64m', '-Xmx512m', *cds, f'-Duser.home={home}', f'-Djava.io.tmpdir={fixture.run_root / "tmp"}', f'-Djava.util.prefs.userRoot={fixture.run_root / "config/prefs"}', '-jar', str(paths[name]), str(document)]
                if args.shed_launcher:
                    env.update(JAVA=str(args.jdk / 'bin/java'), SHED_JAR=str(paths[name]), SHED_CDS='1' if cds else '0')
                    env['JAVA_TOOL_OPTIONS'] = f'-Xms64m -Xmx512m -Duser.home={home} -Djava.io.tmpdir={fixture.run_root / "tmp"} -Djava.util.prefs.userRoot={fixture.run_root / "config/prefs"}'
                    if cds:
                        selected = subprocess.run([str(ROOT / 'scripts/shed-cds.sh'), env['JAVA'], str(paths[name])], env=env, capture_output=True, text=True, check=True)
                        shutil.copyfile(archive, Path(selected.stdout.strip()))
                    command = [str(args.shed_launcher.resolve()), str(document)]
            log_path = output / f'{name}-{len(observations)}-{"calibration" if calibration else "run"}.log'
            with log_path.open('w') as log:
                load = os.getloadavg(); started = time.monotonic()
                process = subprocess.Popen(command, cwd=fixture.run_root / 'work', env=env, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
                window = None
                while time.monotonic() - started < 30:
                    query = subprocess.run(['xdotool', 'search', '--onlyvisible', '--name', 'Shed|Sublime Text|visual-benchmark'], env=env, capture_output=True, text=True)
                    if query.returncode == 0 and query.stdout.strip():
                        window = query.stdout.splitlines()[-1]; break
                    time.sleep(.02)
                if window is None: raise RuntimeError(f'{name}: no visible document window; process exit={process.poll()}')
                mapped_ms = (time.monotonic() - started) * 1000
                subprocess.run(['xdotool', 'windowsize', window, '1120', '760', 'windowmove', window, '0', '0'], env=env, check=True, capture_output=True)
                if calibration:
                    time.sleep(1)
                    for attempt in range(12):
                        if not window_geometry_ready(window, env):
                            time.sleep(.2)
                            continue
                        screenshot = ImageGrab.grab(xdisplay=env['DISPLAY']); png = output / f'{name}-calibration.png'; screenshot.save(png)
                        ocr_png=output/f'{name}-ocr.png'
                        ImageOps.autocontrast(screenshot.crop((0,45,1120,180)).convert('L')).resize((2240,270)).save(ocr_png)
                        ocr = subprocess.run(['tesseract', str(ocr_png), 'stdout', '--psm', '6', 'tsv'], env=env, capture_output=True, text=True, check=True)
                        hits = [row.split('\t') for row in ocr.stdout.splitlines()[1:] if SequenceMatcher(None,row.split('\t')[-1].strip().upper(),MARKER).ratio() >= .8]
                        if hits:
                            left, top, width, height = [int(v)//2 for v in hits[0][6:10]]; top+=45; box = (left + min(30, width // 4), top, left + width, top + height)
                            template = ImageOps.autocontrast(screenshot.crop(box).convert('L')); assert max(ImageStat.Stat(template).stddev) > 10
                            template.save(output/f'{name}-template.png')
                            templates[name] = (box, template); break
                        time.sleep(.2)
                    else: raise RuntimeError(f'{name}: OCR did not verify source marker; see calibration image')
                    return
                box, template = templates[name]; polls = 0; gaps = []; previous = time.monotonic()
                while time.monotonic() - started < 30:
                    if not window_geometry_ready(window, env):
                        time.sleep(.02)
                        continue
                    screenshot = ImageGrab.grab(xdisplay=env['DISPLAY']); captured = time.monotonic(); gaps.append((captured - previous)*1000); previous = captured; polls += 1
                    if source_pixels_ready(screenshot.crop(box), template):
                        ready_ms = (captured - started)*1000; break
                    time.sleep(.02)
                else:
                    screenshot.save(output / f'{name}-failed.png')
                    raise RuntimeError(f'{name}: expected source pixels did not appear')
                time.sleep(1)
                memory = process_memory(process.pid, fixture.root, helper_directory)
                memory_delay_ms = (time.monotonic() - started) * 1000 - ready_ms
                if memory['processes'] < 1: raise RuntimeError('no owned live process for memory sample')
                assert document.read_text() == source
                observations.append({'editor': name, 'mapped_window_ms': mapped_ms, 'verified_source_pixels_ms': ready_ms, 'memory_sample_after_source_ms': memory_delay_ms, 'polls': polls, 'maximum_poll_gap_ms': max(gaps), **memory, 'load': load})
                screenshot.save(output / f'{name}-verified.png')
                print(json.dumps(observations[-1]), flush=True)
        finally:
            if process is not None:
                helpers = owned_processes(process.pid, fixture.root, helper_directory)
                for pid, _ in helpers:
                    try: os.kill(pid, signal.SIGTERM)
                    except ProcessLookupError: pass
                try: os.killpg(process.pid, signal.SIGTERM)
                except ProcessLookupError: pass
                try: process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    os.killpg(process.pid, signal.SIGKILL); process.wait()
                # also retire any remaining helpers in this launch's private process group
                try: os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError: pass
                for pid, _ in owned_processes(process.pid, fixture.root, helper_directory):
                    try: os.kill(pid, signal.SIGKILL)
                    except ProcessLookupError: pass
                deadline = time.monotonic() + 2
                while owned_processes(process.pid, fixture.root, helper_directory):
                    if time.monotonic() > deadline: raise RuntimeError('benchmark helpers did not retire')
                    time.sleep(.02)
            fixture.close()
            if fixture.root.exists(): raise RuntimeError('fixture cleanup failed')

    try:
        for name in paths: run(name, True)
        order = list(paths)
        for iteration in range(args.runs):
            for name in order if iteration % 2 == 0 else order[::-1]: run(name)
        report['metrics'] = {}
        for name in paths:
            selected = [row for row in observations if row['editor'] == name]
            report['metrics'][name] = {}
            for metric in ['verified_source_pixels_ms', 'mapped_window_ms', 'rss_sum_mib', 'pss_mib']:
                values = sorted(row[metric] for row in selected if row[metric] is not None)
                report['metrics'][name][metric] = {'median': values[math.ceil(len(values)*.5)-1], 'p95': values[math.ceil(len(values)*.95)-1]} if values else None
        report['exit'] = 0
    except Exception as error:
        report['errors'].append(str(error)); raise
    finally:
        (output / 'report.json').write_text(json.dumps(report, indent=2)+'\n')
    return report['exit']


if __name__ == '__main__':
    raise SystemExit(main())
