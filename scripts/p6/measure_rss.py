#!/usr/bin/env python3
"""Measure packaged P4 baseline peak RSS inside the network-disabled replay phase."""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

import run_packaged_replays as runner

TIME_BINARY = "/usr/bin/time"


def parse_time_log(text: str) -> dict:
    rss_match = re.search(r"Maximum resident set size \(kbytes\):\s*(\d+)", text)
    elapsed_match = re.search(
        r"Elapsed \(wall clock\) time \(h:mm:ss or m:ss\):\s*([0-9:.]+)", text
    )
    if not rss_match:
        raise runner.PackagedReplayError("GNU time output missing maximum resident set size")
    return {
        "peakRssKb": int(rss_match.group(1)),
        "peakRssMiB": round(int(rss_match.group(1)) / 1024.0, 2),
        "elapsedText": elapsed_match.group(1) if elapsed_match else "UNAVAILABLE",
    }


def count_fixture_rows(bars: Path) -> int:
    rows = len(bars.read_text(encoding="utf-8").splitlines()) - 1
    if rows < 1:
        raise runner.PackagedReplayError(f"fixture bars.csv is empty: {bars}")
    return rows


def measure(
    prepared_dir: Path,
    output_dir: Path,
    repo_root: Path,
    isolator: str,
    java: str,
    force: bool = False,
    allow_dirty: bool = False,
) -> dict:
    if not Path(TIME_BINARY).is_file():
        raise runner.PackagedReplayError(f"GNU time binary missing: {TIME_BINARY}")
    preparation = json.loads((prepared_dir / "preparation.json").read_text(encoding="utf-8"))
    prepared = runner.verify_prepared_inputs(
        preparation, repo_root, allow_dirty=allow_dirty
    )
    jar = prepared["jar"]
    p4_fixture = repo_root / "data/synthetic/p4-replay"
    p4_digests = runner.verify_digest_file(p4_fixture)
    isolation_prefix = runner.validate_isolation(isolator)
    pinned_env = runner.replay_environment()
    source_revision = prepared["sourceRevision"]
    dirty = prepared["dirty"]
    runner.prepare_output_directory(
        output_dir, repo_root, force=force, label="output directory"
    )
    inputs = output_dir / "inputs"
    runner.copy_inputs(p4_fixture, inputs)
    results = output_dir / "results"
    results.mkdir()
    args = runner.cli_args("ttfm-only", inputs, results)
    time_log = output_dir / "time.txt"
    command = [
        *isolation_prefix,
        TIME_BINARY,
        "-v",
        "-o",
        str(time_log),
        java,
        "-jar",
        str(jar),
        *args,
    ]
    result = runner.run_command(command, repo_root, timeout=300, env=pinned_env)
    (output_dir / "stdout.log").write_text(result.stdout or "", encoding="utf-8")
    (output_dir / "stderr.log").write_text(result.stderr or "", encoding="utf-8")
    if result.returncode != 0:
        raise runner.PackagedReplayError(
            f"RSS measurement run failed (exit {result.returncode}): "
            f"{(result.stdout or '')[-1000:]} {(result.stderr or '')[-1000:]}"
        )
    if "ReplayCompleted" not in (result.stdout or ""):
        raise runner.PackagedReplayError("RSS measurement stdout missing ReplayCompleted")
    time_text = time_log.read_text(encoding="utf-8")
    timing = parse_time_log(time_text)
    bars = p4_fixture / "bars.csv"
    rows = count_fixture_rows(bars)
    document = {
        "schemaVersion": "p6-rss-v1",
        "sourceRevision": source_revision,
        "workingTreeClean": not dirty,
        "developmentTrial": allow_dirty,
        "jarPath": str(jar),
        "jarSha256": prepared["jarSha256"],
        "descriptorInventorySha256": prepared["descriptorInventorySha256"],
        "java": java,
        "javaVersion": runner.command_output(
            runner.run_command([java, "-version"], repo_root, env=pinned_env)
        ).strip(),
        "environment": runner.environment_provenance(),
        "fixtureId": "MNQ-P4-SYNTHETIC-v1",
        "fixtureRows": rows,
        "fixtureBytes": bars.stat().st_size,
        "fixtureFiles": {
            name: p4_digests[name]
            for name in ("bars.csv", "instruments.yaml", "calendar.yaml")
        },
        "command": command,
        "arguments": args,
        "exitCode": result.returncode,
        "stdoutSha256": runner.sha256_file(output_dir / "stdout.log"),
        "stderrSha256": runner.sha256_file(output_dir / "stderr.log"),
        "timeLogPath": str(time_log),
        "timeLog": time_text,
        **timing,
        "measuredProcess": "the packaged JVM launched by java -jar inside the network namespace, wrapped directly by GNU time -v",
        "memoryLimitations": (
            "The CSV reader materializes all rows; replay retains the ordered event journal and "
            "report records before publication. This is a single-fixture engineering baseline, not "
            "a capacity threshold or scalability claim for larger or historical datasets."
        ),
        "retention": "Retain time.txt, stdout.log, stderr.log, results/run-0001 artifacts, and this JSON under the revision/executable bundle.",
    }
    runner.write_json(output_dir / "rss-measurement.json", document)
    checksum = runner.sha256_file(output_dir / "rss-measurement.json")
    (output_dir / "rss-measurement.json.sha256").write_text(
        f"{checksum}  rss-measurement.json\n", encoding="utf-8"
    )
    print(
        f"RSS: {document['peakRssKb']} kB ({document['peakRssMiB']} MiB), "
        f"rows={rows}, bytes={document['fixtureBytes']}, elapsed={document['elapsedText']}"
    )
    print(f"Report: {output_dir / 'rss-measurement.json'} sha256={checksum}")
    return document


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prepared-dir", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--repo-root", type=Path, default=runner.repo_root_from_script())
    parser.add_argument("--network-isolator", default="unshare")
    parser.add_argument("--java", default="java")
    parser.add_argument("--force", action="store_true")
    parser.add_argument("--allow-dirty", action="store_true")
    args = parser.parse_args(argv)
    try:
        measure(
            args.prepared_dir.resolve(),
            args.output_dir.resolve(),
            args.repo_root.resolve(),
            args.network_isolator,
            args.java,
            force=args.force,
            allow_dirty=args.allow_dirty,
        )
    except runner.PackagedReplayError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
