#!/usr/bin/env python3
"""Run packaged strict-configuration controls and one-unknown-field probes."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import run_packaged_replays as runner

TTFM_PROFILE = "TTFM_2027_POC_FIXED_H4_M15"
JADECAP_PROFILE = "JADECAP_POC_H1_M5"
BASE_ARGS = [
    "--trading.mode=BACKTEST",
    "--trading.market-data.start=2026-03-09T04:00:00Z",
    "--trading.market-data.end=2026-03-09T17:08:00Z",
    "--trading.market-data.contract-id=MNQ-SYNTHETIC",
    "--trading.market-data.timeframes=5m,15m,1h,4h,1d",
    "--trading.market-data.calendar-revision=MNQ-P5-SYNTHETIC-v1",
    f"--trading.strategies.enabled-profile-ids={JADECAP_PROFILE}",
    "--trading.strategies.jadecap.location-lookback=12",
    *runner.BACKTESTING_ARGS,
]


def base_args(inputs: Path, results: Path) -> list[str]:
    return [
        *BASE_ARGS,
        f"--trading.market-data.csv-path={inputs / 'bars.csv'}",
        f"--trading.market-data.instrument-metadata-path={inputs / 'instruments.yaml'}",
        f"--trading.market-data.calendar-path={inputs / 'calendar.yaml'}",
        f"--trading.market-data.results-directory={results}",
    ]


def probe_definitions() -> list[dict[str, str]]:
    return [
        {
            "namespace": "trading",
            "validField": "trading.mode",
            "unknownField": "unknown-root-field",
            "negativeArg": "--trading.unknown-root-field=1",
        },
        {
            "namespace": "trading.market-data",
            "validField": "trading.market-data.timeframes",
            "unknownField": "timeframess",
            "negativeArg": "--trading.market-data.timeframess=garbage",
        },
        {
            "namespace": "trading.backtesting",
            "validField": "trading.backtesting.initial-capital",
            "unknownField": "unknown-backtesting-property",
            "negativeArg": "--trading.backtesting.unknown-backtesting-property=1",
        },
        {
            "namespace": "trading.strategies",
            "validField": "trading.strategies.enabled-profile-ids",
            "unknownField": "enabled-profile-idss",
            "negativeArg": "--trading.strategies.enabled-profile-idss=garbage",
        },
        {
            "namespace": "trading.strategies.jadecap",
            "validField": "trading.strategies.jadecap.location-lookback",
            "unknownField": "unknown-jadecap-property",
            "negativeArg": "--trading.strategies.jadecap.unknown-jadecap-property=12",
        },
    ]


def error_context_matches(log_text: str, field: str) -> bool:
    lowered = log_text.lower()
    return field in log_text and any(
        token in lowered
        for token in ("unknown", "failed to bind", "unsupported", "invalid", "property")
    )


def classify_probe(definition: dict[str, str], valid: dict, negative: dict) -> dict:
    negative_log = (
        Path(negative["stdoutLog"]).read_text(encoding="utf-8")
        + "\n"
        + Path(negative["stderrLog"]).read_text(encoding="utf-8")
    )
    diagnostic_match = error_context_matches(negative_log, definition["unknownField"])
    no_replay_start = (
        not negative["stdoutHasSnapshot"]
        and not negative["stdoutHasReplayCompleted"]
        and negative["resultEntries"] == []
    )
    valid_passed = (
        valid["exitCode"] == 0
        and valid["stdoutHasReplayCompleted"]
        and valid["completedRunDirectories"] == 1
        and valid["manifestStatus"] == "COMPLETED"
    )
    negative_passed = (
        negative["exitCode"] != 0
        and diagnostic_match
        and no_replay_start
        and negative["completedRunDirectories"] == 0
    )
    passed = valid_passed and negative_passed
    return {
        "status": "PASS" if passed else "FAIL",
        "passed": passed,
        "diagnosticMatchesField": diagnostic_match,
        "noReplayStart": no_replay_start,
        "validPassed": valid_passed,
        "negativePassed": negative_passed,
    }


def execute_probe(
    prepared_dir: Path,
    output_dir: Path,
    repo_root: Path,
    isolator: str,
    java: str,
    force: bool = False,
    allow_dirty: bool = False,
) -> dict:
    preparation = json.loads((prepared_dir / "preparation.json").read_text(encoding="utf-8"))
    prepared = runner.verify_prepared_inputs(
        preparation, repo_root, allow_dirty=allow_dirty
    )
    jar = prepared["jar"]
    fixture = prepared["fixture"]
    isolation_prefix = runner.validate_isolation(isolator)
    pinned_env = runner.replay_environment()
    source_revision = prepared["sourceRevision"]
    dirty = prepared["dirty"]
    runner.prepare_output_directory(
        output_dir, repo_root, force=force, label="output directory"
    )
    namespace_results = []
    all_passed = True
    for definition in probe_definitions():
        namespace = definition["namespace"]
        namespace_dir = output_dir / namespace
        namespace_dir.mkdir(parents=True)
        valid_results = namespace_dir / "valid-results"
        valid_results.mkdir()
        inputs = namespace_dir / "inputs"
        runner.copy_inputs(fixture, inputs)
        valid_args = base_args(inputs, valid_results)
        valid = run_probe(
            jar,
            valid_args,
            isolation_prefix,
            java,
            namespace_dir / "valid",
            pinned_env,
        )
        negative_results = namespace_dir / "negative-results"
        negative_results.mkdir()
        negative_inputs = namespace_dir / "negative-inputs"
        runner.copy_inputs(fixture, negative_inputs)
        negative_args = base_args(negative_inputs, negative_results) + [definition["negativeArg"]]
        negative = run_probe(
            jar,
            negative_args,
            isolation_prefix,
            java,
            namespace_dir / "negative",
            pinned_env,
        )
        classification = classify_probe(definition, valid, negative)
        all_passed = all_passed and classification["passed"]
        namespace_results.append(
            {
                "namespace": namespace,
                "validField": definition["validField"],
                "unknownField": definition["unknownField"],
                "negativeArg": definition["negativeArg"],
                "status": classification["status"],
                "validControl": {
                    "status": "PASS" if classification["validPassed"] else "FAIL",
                    **valid,
                },
                "negativeProbe": {
                    "status": "PASS" if classification["negativePassed"] else "FAIL",
                    "diagnosticMatchesField": classification["diagnosticMatchesField"],
                    "noReplayStart": classification["noReplayStart"],
                    "noSuccessArtifacts": negative["completedRunDirectories"] == 0
                    and not negative["resultEntries"],
                    **negative,
                },
            }
        )
    document = {
        "schemaVersion": "p6-configuration-probes-v1",
        "sourceRevision": source_revision,
        "workingTreeClean": not dirty,
        "developmentTrial": allow_dirty,
        "jarPath": str(jar),
        "jarSha256": prepared["jarSha256"],
        "descriptorInventorySha256": prepared["descriptorInventorySha256"],
        "isolation": {
            "mode": "unshare-network-namespace",
            "commandPrefix": isolation_prefix,
            "verified": True,
        },
        "environment": runner.environment_provenance(),
        "namespaces": namespace_results,
        "allNamespacesPassed": all_passed,
    }
    runner.write_json(output_dir / "configuration-probes.json", document)
    checksum = runner.sha256_file(output_dir / "configuration-probes.json")
    (output_dir / "configuration-probes.json.sha256").write_text(
        f"{checksum}  configuration-probes.json\n", encoding="utf-8"
    )
    for result in namespace_results:
        print(
            f"{result['namespace']}: {result['status']} "
            f"valid={result['validControl']['status']} "
            f"negative={result['negativeProbe']['status']}"
        )
    print(f"Probes: {output_dir / 'configuration-probes.json'} sha256={checksum}")
    return document


def run_probe(
    jar: Path,
    args: list[str],
    isolation_prefix: list[str],
    java: str,
    log_dir: Path,
    env: dict[str, str],
) -> dict:
    command = [*isolation_prefix, java, "-jar", str(jar), *args]
    result = runner.run_command(command, Path.cwd(), timeout=300, env=env)
    log_dir.mkdir(parents=True, exist_ok=True)
    (log_dir / "stdout.log").write_text(result.stdout or "", encoding="utf-8")
    (log_dir / "stderr.log").write_text(result.stderr or "", encoding="utf-8")
    output = ((result.stdout or "") + "\n" + (result.stderr or "")).strip()
    results_dir = next(
        arg.split("=", 1)[1]
        for arg in args
        if arg.startswith("--trading.market-data.results-directory=")
    )
    results_path = Path(results_dir)
    entries = sorted(path.name for path in results_path.iterdir()) if results_path.is_dir() else []
    completed_runs = []
    for path in results_path.glob("run-*") if results_path.is_dir() else []:
        manifest = path / "run-manifest.json"
        if manifest.is_file():
            try:
                document = json.loads(manifest.read_text(encoding="utf-8"))
            except json.JSONDecodeError:
                document = {}
            completed_runs.append({"name": path.name, "manifestStatus": document.get("status")})
    statuses = {item["manifestStatus"] for item in completed_runs}
    return {
        "arguments": args,
        "environment": runner.environment_provenance(),
        "exitCode": result.returncode,
        "stdoutHasSnapshot": "Snapshot watermark=" in (result.stdout or ""),
        "stdoutHasReplayCompleted": "ReplayCompleted" in (result.stdout or ""),
        "resultEntries": entries,
        "completedRunDirectories": len(completed_runs),
        "manifestStatus": "COMPLETED"
        if statuses == {"COMPLETED"}
        else ",".join(sorted(status or "MISSING" for status in statuses)),
        "output": output[-4000:],
        "stdoutLog": str(log_dir / "stdout.log"),
        "stderrLog": str(log_dir / "stderr.log"),
    }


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
        document = execute_probe(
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
    return 0 if document["allNamespacesPassed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
