#!/usr/bin/env python3
"""Qualify completion and diagnostics with a fixed peer, and compare syntax paint on private Xvfb."""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import sys

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest

ROOT = Path(__file__).resolve().parents[1]
JAVA_SOURCES = ROOT / "src/benchmark/java/shed"
TEST_FIXTURE = ROOT / "src/test/java/shed/InProcessLspFixture.java"


def run_probe(jdk, jar, probe, output, label, lines, editor="candidate", idle_syntax=False):
    fixture = Fixture()
    try:
        fixture.validate()
        work = fixture.run_root / "work"
        classes = fixture.run_root / "classes"
        classes.mkdir()
        config = fixture.run_root / "home/.shed"
        config.mkdir()
        (config / "config.toml").write_text(
            'schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n'
        )
        sources = [JAVA_SOURCES / (probe + ".java")]
        if probe == "LanguageResponseQualification":
            sources.append(TEST_FIXTURE)
        subprocess.run([jdk / "bin/javac", "-cp", jar, "-d", classes, *sources],
                       cwd=work, env=fixture.env, check=True, timeout=60)
        document = work / "Sample.java"
        arguments = [document]
        if probe == "LanguageResponseQualification":
            document.write_text("class Sample {}\nuniqu\n")
            sibling = work / "Sibling.txt"
            sibling.write_text("uniqueLocal\n"
                               + "".join(f"class Entry{index:06d} {{ int field{index:06d}; }}\n" for index in range(lines)))
            arguments.extend((sibling, editor))
        else:
            document.write_text("class Widget { int value = 42; String text = \"text\"; } // comment\n" * lines)
            if idle_syntax:
                sibling = work / "Other.java"
                sibling.write_text("interface Other {}\n")
                arguments.append(sibling)
        command = [
            "/usr/bin/xvfb-run", "-a", "-s", "-screen 0 1440x900x24 -dpi 96 -nolisten tcp",
            jdk / "bin/java", "-Xms64m", "-Xmx512m", f"-Duser.home={fixture.env['HOME']}",
            f"-Djava.io.tmpdir={fixture.env['TMPDIR']}", f"-Djava.util.prefs.userRoot={fixture.run_root / 'config/prefs'}",
            "-cp", f"{classes}:{jar}", "shed." + probe, *arguments,
        ]
        with (output / f"{label}.log").open("w") as log:
            process = subprocess.Popen(command, cwd=work, env=fixture.env, stdout=log,
                                       stderr=subprocess.STDOUT, start_new_session=True)
            try:
                process.wait(timeout=120)
            except BaseException:
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                process.wait()
                raise
        result = (output / f"{label}.log").read_text()
        prefix = "LANGUAGE_RESPONSE_PASS " if probe == "LanguageResponseQualification" else "CODE_VIEWPORT_PASS "
        if process.returncode:
            raise RuntimeError(f"{label} exited {process.returncode}. See {label}.log")
        return json.loads(next(line.removeprefix(prefix) for line in result.splitlines() if line.startswith(prefix)))
    finally:
        fixture.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", required=True, type=Path)
    parser.add_argument("--candidate", required=True, type=Path)
    parser.add_argument("--jdk", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pairs", type=int, default=3, choices=range(1, 7))
    parser.add_argument("--lines", type=int, default=150_000, choices=(15_000, 150_000))
    parser.add_argument("--syntax-only", action="store_true")
    parser.add_argument("--idle-syntax", action="store_true", help="Wait after opening and check rapid buffer switches")
    parser.add_argument("--language-only", action="store_true")
    parser.add_argument("--compare-language", action="store_true", help="Also run the language flow on a serialized baseline")
    args = parser.parse_args()
    if args.syntax_only and args.language_only:
        parser.error("choose either --syntax-only or --language-only")
    jdk = args.jdk.resolve(strict=True)
    baseline, candidate = (path.resolve(strict=True) for path in (args.baseline, args.candidate))
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    report = {"lines": args.lines, "idle_syntax": args.idle_syntax, "baseline_sha256": digest(baseline), "candidate_sha256": digest(candidate),
              "syntax": [], "language": [], "exit": 1}
    try:
        if not args.language_only:
            versions = {"baseline": baseline, "candidate": candidate}
            for pair in range(args.pairs):
                for label in versions if pair % 2 == 0 else reversed(versions):
                    values = run_probe(jdk, versions[label], "CodeViewportQualification", output, f"syntax-{pair}-{label}",
                                       args.lines, idle_syntax=args.idle_syntax)
                    report["syntax"].append(dict(values, pair=pair, editor=label))
                    print(f"syntax {pair} {label} passed", flush=True)
        if not args.syntax_only:
            versions = {"baseline": baseline, "candidate": candidate} if args.compare_language else {"candidate": candidate}
            for sample in range(args.pairs):
                for label in versions if sample % 2 == 0 else reversed(versions):
                    values = run_probe(jdk, versions[label], "LanguageResponseQualification", output,
                                       f"language-{sample}-{label}", args.lines, label)
                    report["language"].append(dict(values, sample=sample, editor=label))
                    print(f"language {sample} {label} passed", flush=True)
        report["exit"] = 0
    finally:
        (output / "report.json").write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    main()
