#!/usr/bin/env python3
"""Compare startup, diagnostic viewport paint, and language-server backpressure."""
import argparse
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import sys

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest

ROOT = Path(__file__).resolve().parents[1]
PROBES = ROOT / "src/benchmark/java/shed"
PEER = ROOT / "src/test/java/shed/InProcessLspFixture.java"


def prepare_repository(path, branch, env):
    path.mkdir()
    subprocess.run(["git", "init", "-q", "-b", branch], cwd=path, env=env, check=True)
    subprocess.run(["git", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                    "-c", "commit.gpgSign=false", "commit", "--allow-empty", "-qm", "Fixture"],
                   cwd=path, env=env, check=True)


def prepare_startup(scenario, work, env):
    arguments = []
    entries, source, other = 0, "-", "-"
    directory = work
    if scenario.startswith("project"):
        directory = work / "project"
        arguments.append(directory)
        prepare_repository(directory, "audit", env)
        entries = 2000 if scenario == "project-wide" else 8
        for i in range(entries - 1):
            (directory / f"Entry-{i:04d}.txt").touch()
        nested = directory / "nested"
        nested.mkdir()
        (nested / "Child.txt").touch()
        if scenario == "project-wide":
            other = work / "other"
            prepare_repository(other, "other", env)
            (other / "Replacement.txt").touch()
    if scenario.endswith("file"):
        source = directory / "Audit.java"
        source.write_text("".join(f'public class Widget{i:06d} {{ String value = "text"; int count = 42; }} // comment\n'
                                  for i in range(15000)))
        arguments.append(source)
    return [str(entries), source, other, *arguments]


def run(jdk, jar, probe, output, case, side, pair):
    fixture = Fixture()
    work = fixture.run_root / "work"
    log_path = output / f"{case}-{pair}-{side}.log"
    try:
        fixture.validate()
        classes = fixture.run_root / "classes"
        classes.mkdir()
        cfg = fixture.run_root / "home/.shed"
        cfg.mkdir()
        (cfg / "config.toml").write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
        arguments = []
        sources = [PROBES / f"{probe}.java"]
        if probe == "StartupReadinessQualification":
            arguments = prepare_startup(case, work, fixture.env)
        else:
            sources.append(PEER)
            if probe == "DiagnosticPaintQualification":
                source = work / "Audit.java"
                source.write_text('class Widget { int count = 42; } // comment\n' * 5000)
                arguments = [source]
            else:
                arguments = [side]
        subprocess.run([jdk / "bin/javac", "-cp", jar, "-d", classes, *sources],
                       cwd=work, env=fixture.env, check=True, timeout=40)
        command = [jdk / "bin/java", "-Xms64m", "-Xmx512m", "-Dshed.startup.profile=true",
                   f"-Duser.home={fixture.env['HOME']}", f"-Djava.io.tmpdir={fixture.env['TMPDIR']}",
                   f"-Djava.util.prefs.userRoot={fixture.run_root / 'config/prefs'}",
                   "-cp", f"{classes}:{jar}", f"shed.{probe}", *arguments]
        if probe == "LspWriteQualification":
            command.insert(1, "-Djava.awt.headless=true")
        else:
            command = ["/usr/bin/xvfb-run", "-a", "-s", "-screen 0 1440x900x24 -dpi 96 -nolisten tcp", *command]
        with log_path.open("w") as log:
            process = subprocess.Popen(command, cwd=work, env=fixture.env, stdout=log,
                                       stderr=subprocess.STDOUT, start_new_session=True)
            try:
                process.wait(timeout=75)
            except BaseException:
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                process.wait()
                raise
        if process.returncode:
            raise RuntimeError(f"{case} {side} exit {process.returncode}. See {log_path.name}")
        raw = log_path.read_text()
        prefix = {"StartupReadinessQualification": "STARTUP_READINESS ",
                  "DiagnosticPaintQualification": "DIAGNOSTIC_PAINT ", "LspWriteQualification": "LSP_WRITE "}[probe]
        results = [json.loads(line.removeprefix(prefix)) for line in raw.splitlines() if line.startswith(prefix)]
        if probe == "StartupReadinessQualification":
            assert len(results) == 1
            phases = {name: float(value) for name, value in re.findall(r"^  ([\w ]+?) +([\d.]+) ms$", raw, re.M)}
            assert "JVM launch to visible" in phases
            return dict(results[0], phases=phases)
        if probe == "DiagnosticPaintQualification":
            assert len(results) == 6
            return results
        assert len(results) == 1
        return results[0]
    finally:
        fixture.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("jdk", "baseline", "candidate", "output"):
        parser.add_argument(f"--{name}", type=Path, required=True)
    parser.add_argument("--pairs", type=int, choices=range(1, 9), default=3)
    parser.add_argument("--case", choices=("blank", "file", "project-file", "project-wide", "diagnostic", "backpressure"), action="append")
    args = parser.parse_args()
    jdk = args.jdk.resolve(strict=True)
    artifacts = {name: getattr(args, name).resolve(strict=True) for name in ("baseline", "candidate")}
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    cases = args.case or ["blank", "file", "project-file", "project-wide", "diagnostic", "backpressure"]
    report = {"artifacts": {name: digest(path) for name, path in artifacts.items()}, "observations": [], "exit": 1}
    try:
        for pair in range(args.pairs):
            for case in cases:
                probe = {"diagnostic": "DiagnosticPaintQualification", "backpressure": "LspWriteQualification"}.get(
                    case, "StartupReadinessQualification")
                for side in artifacts if pair % 2 == 0 else reversed(artifacts):
                    values = run(jdk, artifacts[side], probe, output, case, side, pair)
                    report["observations"].append({"case": case, "build": side, "pair": pair, "measurements": values})
                    print(f"{case} {side} {pair} passed", flush=True)
        report["exit"] = 0
    finally:
        (output / "report.json").write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    main()
