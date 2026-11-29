#!/usr/bin/env python3
"""Opt-in native decoder and live HTTPS Markdown video qualification; no desktop window or audio device."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import time

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--jar', type=Path, default=ROOT / 'target/shed-2.0.0.jar')
    parser.add_argument('--video', required=True, type=Path, help='Original README .mov recording')
    parser.add_argument('--output', required=True, type=Path, help='New output directory')
    args = parser.parse_args()
    jar, jdk, video = args.jar.resolve(strict=True), args.jdk.resolve(strict=True), args.video.resolve(strict=True)
    output = args.output.absolute()
    output.mkdir(parents=True, exist_ok=False)
    fixture = Fixture()
    started = time.monotonic()
    report = {'headless': True, 'live_https': True, 'physical_audio': False, 'jar_sha256': digest(jar),
              'video_sha256': digest(video), 'exit': 1}
    try:
        fixture.validate()
        classes = fixture.run_root / 'classes'
        classes.mkdir()
        source = ROOT / 'src/benchmark/java/shed/VideoPreviewSmoke.java'
        report['probe_sha256'] = digest(source)
        subprocess.run([str(jdk / 'bin/javac'), '-cp', str(jar), '-d', str(classes), str(source)],
                       env=fixture.env, check=True, timeout=30, capture_output=True, text=True)
        audio = fixture.run_root / 'audio.mp4'
        ffmpeg = shutil.which('ffmpeg', path=fixture.env['PATH'])
        if ffmpeg is None:
            raise OSError('ffmpeg is required to generate the synthetic AAC fixture')
        subprocess.run([ffmpeg, '-v', 'error', '-f', 'lavfi', '-i', 'testsrc=size=160x96:rate=15',
                        '-f', 'lavfi', '-i', 'sine=frequency=440:sample_rate=48000', '-t', '1',
                        '-c:v', 'mpeg4', '-q:v', '5', '-pix_fmt', 'yuv420p', '-c:a', 'aac', str(audio)],
                       env=fixture.env, stdin=subprocess.DEVNULL, check=True, capture_output=True, text=True, timeout=20)
        command = [str(jdk / 'bin/java'), '-Xmx512m', '-Djava.awt.headless=true',
                   f'-Duser.home={fixture.env["HOME"]}', f'-Djava.io.tmpdir={fixture.env["TMPDIR"]}',
                   f'-Djava.util.prefs.userRoot={fixture.run_root / "home/prefs"}',
                   '-cp', str(classes) + ':' + str(jar), 'shed.VideoPreviewSmoke', str(video), str(output), str(audio)]
        result = subprocess.run(command, env=fixture.env, stdin=subprocess.DEVNULL,
                                capture_output=True, text=True, timeout=180)
        report.update(command=command, stdout=result.stdout, stderr=result.stderr,
                      exit=0 if result.returncode == 0 and 'VIDEO_SMOKE_PASS' in result.stdout.splitlines() else 1)
    except (OSError, subprocess.SubprocessError) as error:
        report.update(error=str(error), stdout=getattr(error, 'stdout', None), stderr=getattr(error, 'stderr', None))
    finally:
        fixture.close()
        report.update(fixture_removed=not fixture.root.exists(), seconds=round(time.monotonic() - started, 3))
        (output / 'report.json').write_text(json.dumps(report, indent=2, default=str) + '\n')
    print('Markdown video:', report['exit'], output / 'report.json')
    return report['exit']


if __name__ == '__main__':
    raise SystemExit(main())
