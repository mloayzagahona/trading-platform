#!/usr/bin/env python3
"""Prepare and run the P6 packaged offline replay pairs with retained provenance."""

from __future__ import annotations

import argparse
import csv
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

NINE_ARTIFACTS = [
    "run-manifest.json",
    "signals.csv",
    "rejected-signals.csv",
    "orders.csv",
    "fills.csv",
    "trades.csv",
    "equity-curve.csv",
    "events.jsonl",
    "backtest-results.json",
]
TTFM_PROFILE = "TTFM_2027_POC_FIXED_H4_M15"
JADECAP_PROFILE = "JADECAP_POC_H1_M5"
P4_REVISION = "MNQ-P4-SYNTHETIC-v1"
P5_REVISION = "MNQ-P5-SYNTHETIC-v1"
EXPECTED_ARTIFACTS = set(NINE_ARTIFACTS)
CONTROLLED_ENV_PREFIXES = ("TRADING_", "SPRING_")
CONTROLLED_ENV_NAMES = {
    "JAVA_TOOL_OPTIONS",
    "_JAVA_OPTIONS",
    "JDK_JAVA_OPTIONS",
    "CLASSPATH",
    "TZ",
    "LANG",
    "LC_ALL",
    "LC_CTYPE",
    "LC_MESSAGES",
}
PINNED_ENV = {"TZ": "UTC", "LANG": "C.UTF-8", "LC_ALL": "C.UTF-8"}
EXPECTED_HASHES_PATH = Path(__file__).with_name("expected-hashes.json")


def load_expected_hashes(path: Path = EXPECTED_HASHES_PATH) -> dict[str, str]:
    document = json.loads(path.read_text(encoding="utf-8"))
    hashes = document.get("canonicalHashes")
    if document.get("schemaVersion") != "p6-expected-hashes-v1" or not isinstance(hashes, dict):
        raise PackagedReplayError(f"invalid expected hashes file: {path}")
    return {str(key): str(value) for key, value in hashes.items()}


EXPECTED_HASHES = load_expected_hashes()
CASES = {
    "ttfm-only": {
        "fixture": "p4",
        "fixtureId": "MNQ-P4-SYNTHETIC-v1",
        "fixtureSource": "data/synthetic/p4-replay",
        "profiles": TTFM_PROFILE,
        "timeframes": "1m,15m,1h,4h,1d",
        "start": "2026-02-01T23:00:00Z",
        "end": "2026-03-09T14:02:00Z",
        "revision": P4_REVISION,
    },
    "combined-same-direction": {
        "fixture": "p4",
        "fixtureId": "MNQ-P4-SYNTHETIC-v1",
        "fixtureSource": "data/synthetic/p4-replay",
        "profiles": f"{TTFM_PROFILE},{JADECAP_PROFILE}",
        "timeframes": "1m,15m,1h,4h,1d,5m",
        "start": "2026-02-01T23:00:00Z",
        "end": "2026-03-09T14:02:00Z",
        "revision": P4_REVISION,
    },
    "jadecap-bullish": {
        "fixture": "jadecap",
        "fixtureId": "MNQ-P5-SYNTHETIC-v1",
        "fixtureSource": "exported bullish P5ReplayFixture fill case",
        "profiles": JADECAP_PROFILE,
        "timeframes": "5m,15m,1h,4h,1d",
        "start": "2026-03-09T04:00:00Z",
        "end": "2026-03-09T17:08:00Z",
        "revision": P5_REVISION,
    },
}
BACKTESTING_ARGS = [
    "--trading.backtesting.initial-capital=10000.00",
    "--trading.backtesting.quantity=1",
    "--trading.backtesting.max-positions-per-instrument=1",
    "--trading.backtesting.max-pending-entries-per-instrument=1",
    "--trading.backtesting.fee-per-contract-per-side=0.40",
    "--trading.backtesting.slippage-ticks-per-market-or-stop-fill=1",
    "--trading.backtesting.spread-ticks=1",
    "--trading.backtesting.price-reference=TRADE_PRICE_PROXY",
    "--trading.backtesting.ambiguous-exit-policy=STOP_FIRST",
    "--trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH",
    "--trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG",
    "--trading.backtesting.conflict-policy=REJECT_OPPOSING",
]


class PackagedReplayError(RuntimeError):
    """Raised when preparation, isolation, execution, or comparison cannot prove acceptance."""


class IsolationError(PackagedReplayError):
    """Raised when networking cannot be disabled before any replay starts."""


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def sha256_text(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def write_json(path: Path, document: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(document, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def repo_root_from_script() -> Path:
    return Path(__file__).resolve().parents[2]


def verify_digest_file(directory: Path) -> dict[str, str]:
    digest_file = directory / "digests.sha256"
    if not digest_file.is_file():
        raise PackagedReplayError(f"missing fixture digest file: {digest_file}")
    recorded: dict[str, str] = {}
    for line in digest_file.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        parts = line.split(None, 1)
        if len(parts) != 2:
            raise PackagedReplayError(f"malformed fixture digest line: {line}")
        expected, name = parts
        name = name.strip()
        target = directory / name
        if not target.is_file():
            raise PackagedReplayError(f"fixture digest refers to missing file: {target}")
        actual = sha256_file(target)
        if actual != expected:
            raise PackagedReplayError(f"fixture digest mismatch for {target}: {actual} != {expected}")
        recorded[name] = actual
    return recorded


def replay_environment() -> dict[str, str]:
    """Build the minimal pinned child environment used by packaged JVMs."""
    environment = {
        name: os.environ[name] for name in ("PATH", "HOME", "JAVA_HOME") if name in os.environ
    }
    environment.update(PINNED_ENV)
    return environment


def relevant_ambient_names(environ: dict[str, str] | None = None) -> list[str]:
    source = os.environ if environ is None else environ
    return sorted(
        name
        for name in source
        if name.upper().startswith(CONTROLLED_ENV_PREFIXES)
        or name.upper() in CONTROLLED_ENV_NAMES
    )


def environment_provenance(environ: dict[str, str] | None = None) -> dict:
    return {
        "mode": "pinned-minimal-child-environment",
        "pinnedVariables": dict(PINNED_ENV),
        "retainedInheritedVariables": ["HOME", "JAVA_HOME", "PATH"],
        "strippedAmbientVariables": relevant_ambient_names(environ),
        "note": (
            "Child JVMs receive only inherited HOME/PATH/JAVA_HOME plus pinned TZ/LANG/LC_ALL; "
            "ambient TRADING_*, SPRING_*, JAVA_TOOL_OPTIONS, _JAVA_OPTIONS, "
            "JDK_JAVA_OPTIONS, CLASSPATH, and locale variables are removed."
        ),
    }


def run_command(
    command: list[str],
    cwd: Path,
    timeout: int = 600,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:
    try:
        return subprocess.run(
            command, cwd=cwd, text=True, capture_output=True, timeout=timeout, env=env
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        raise PackagedReplayError(
            f"command failed to execute: {command[0]}: {error}"
        ) from error


def command_output(result: subprocess.CompletedProcess[str]) -> str:
    return (result.stdout or "") + (result.stderr or "")


def git_provenance(
    repo_root: Path, allow_dirty: bool = False
) -> tuple[str, bool, list[str]]:
    revision = run_command(["git", "rev-parse", "HEAD"], repo_root)
    if revision.returncode != 0:
        raise PackagedReplayError(f"cannot read git revision: {command_output(revision)}")
    status = run_command(["git", "status", "--porcelain"], repo_root)
    if status.returncode != 0:
        raise PackagedReplayError(f"cannot read git status: {command_output(status)}")
    dirty = bool(status.stdout.strip())
    if dirty and not allow_dirty:
        raise PackagedReplayError(
            "working tree is dirty; final evidence requires a clean identified revision "
            "(use --allow-dirty only for development trials)"
        )
    return revision.stdout.strip(), dirty, status.stdout.splitlines()


def resolve_work_path(path: Path, repo_root: Path, label: str) -> Path:
    resolved = path.resolve()
    protected = [Path("/"), Path.home().resolve(), repo_root.resolve(), Path.cwd().resolve()]
    for root in protected:
        if resolved == root or resolved in root.parents:
            raise PackagedReplayError(f"refusing unsafe {label} path: {resolved}")
    return resolved


def prepare_output_directory(
    path: Path, repo_root: Path, force: bool = False, label: str = "output directory"
) -> Path:
    resolved = resolve_work_path(path, repo_root, label)
    if resolved.exists():
        if not resolved.is_dir():
            raise PackagedReplayError(f"{label} is not a directory: {resolved}")
        if any(resolved.iterdir()):
            if not force:
                raise PackagedReplayError(
                    f"{label} is not empty; pass --force to replace it: {resolved}"
                )
            shutil.rmtree(resolved)
    resolved.mkdir(parents=True, exist_ok=True)
    return resolved


def record_process(
    log_dir: Path,
    name: str,
    command: list[str],
    result: subprocess.CompletedProcess[str],
) -> dict:
    stdout_log = log_dir / f"{name}.stdout.log"
    stderr_log = log_dir / f"{name}.stderr.log"
    stdout_log.write_text(result.stdout or "", encoding="utf-8")
    stderr_log.write_text(result.stderr or "", encoding="utf-8")
    return {
        "command": command,
        "exitCode": result.returncode,
        "stdoutSha256": sha256_file(stdout_log),
        "stderrSha256": sha256_file(stderr_log),
        "stdoutLog": str(stdout_log),
        "stderrLog": str(stderr_log),
    }


def prepare(
    repo_root: Path,
    artifacts_dir: Path,
    skip_build: bool,
    force: bool = False,
    allow_dirty: bool = False,
) -> None:
    artifacts_dir = resolve_work_path(artifacts_dir, repo_root, "artifacts directory")
    artifacts_dir.mkdir(parents=True, exist_ok=True)
    source_revision, dirty, status_lines = git_provenance(repo_root, allow_dirty=allow_dirty)
    pinned_env = replay_environment()
    mvnw = repo_root / "mvnw"
    if not mvnw.is_file():
        raise PackagedReplayError(f"Maven wrapper not found: {mvnw}")
    build_invocation: dict = {"skipped": True}
    if not skip_build:
        build_command = [
            str(mvnw),
            "-B",
            "-pl",
            "trading-app",
            "-am",
            "-DskipTests",
            "package",
        ]
        result = run_command(build_command, repo_root, env=pinned_env)
        build_invocation = record_process(artifacts_dir, "build", build_command, result)
        if result.returncode != 0:
            raise PackagedReplayError(
                f"packaged build failed (exit {result.returncode}):\n{command_output(result)}"
            )
    jar_candidates = sorted(
        path for path in (repo_root / "trading-app/target").glob("trading-app-*.jar")
        if path.is_file()
    )
    if len(jar_candidates) != 1:
        raise PackagedReplayError(f"expected one packaged JAR, found: {jar_candidates}")
    jar = jar_candidates[0]
    fixture_dir = prepare_output_directory(
        artifacts_dir / "fixtures" / "jadecap-bullish",
        repo_root,
        force=force,
        label="fixture output directory",
    )
    descriptor_inventory = artifacts_dir / "descriptor-inventory.json"
    if descriptor_inventory.exists():
        descriptor_inventory.unlink()
    export_command = [
        str(mvnw),
        "-B",
        "-pl",
        "trading-app",
        "-am",
        "-Dtest=P6FixtureExportTest,P6DescriptorInventoryTest",
        "-Dsurefire.failIfNoSpecifiedTests=false",
        f"-Dp6.fixture.output={fixture_dir}",
        f"-Dp6.descriptor.inventory={descriptor_inventory}",
        "test",
    ]
    export = run_command(export_command, repo_root, env=pinned_env)
    export_invocation = record_process(
        artifacts_dir, "export", export_command, export
    )
    if export.returncode != 0:
        raise PackagedReplayError(
            f"fixture/descriptor preparation failed (exit {export.returncode}):\n{command_output(export)}"
        )
    if not descriptor_inventory.is_file():
        raise PackagedReplayError(f"descriptor inventory was not written: {descriptor_inventory}")
    validate_descriptor_inventory(descriptor_inventory)
    fixture_digests = verify_digest_file(fixture_dir)
    java_version = command_output(run_command(["java", "-version"], repo_root, env=pinned_env))
    maven_version = command_output(run_command([str(mvnw), "-v"], repo_root, env=pinned_env))
    document = {
        "schemaVersion": "p6-preparation-v1",
        "repositoryRoot": str(repo_root.resolve()),
        "sourceRevision": source_revision,
        "workingTreeClean": not dirty,
        "gitStatus": status_lines,
        "jarPath": str(jar.resolve()),
        "jarSha256": sha256_file(jar),
        "javaVersion": java_version.strip(),
        "mavenVersion": maven_version.strip(),
        "environment": environment_provenance(),
        "buildCallerEnvironment": {
            "relevantVariableNames": relevant_ambient_names(),
            "note": "Caller variable names recorded without values to avoid leaking secrets; replay uses the pinned child environment.",
        },
        "buildInvocation": build_invocation,
        "exportInvocation": export_invocation,
        "fixtureDirectory": str(fixture_dir),
        "fixtureDigests": fixture_digests,
        "descriptorInventory": str(descriptor_inventory),
        "descriptorInventorySha256": sha256_file(descriptor_inventory),
    }
    write_json(artifacts_dir / "preparation.json", document)
    print(f"Prepared jar={jar} sha256={document['jarSha256']}")
    print(f"Prepared fixture={fixture_dir}")
    print(f"Prepared descriptor inventory={descriptor_inventory}")


def verify_prepared_inputs(
    preparation: dict,
    repo_root: Path,
    allow_dirty: bool = False,
) -> dict:
    jar = Path(preparation["jarPath"]).resolve()
    if not jar.is_file():
        raise PackagedReplayError(f"prepared JAR missing: {jar}")
    if sha256_file(jar) != preparation.get("jarSha256"):
        raise PackagedReplayError("prepared JAR digest changed; rerun preparation")
    fixture = Path(preparation["fixtureDirectory"]).resolve()
    fixture_digests = verify_digest_file(fixture)
    if fixture_digests != preparation.get("fixtureDigests"):
        raise PackagedReplayError("prepared fixture digests changed; rerun preparation")
    descriptor_path = Path(preparation["descriptorInventory"]).resolve()
    if not descriptor_path.is_file():
        raise PackagedReplayError(f"descriptor inventory missing: {descriptor_path}")
    descriptor_sha = sha256_file(descriptor_path)
    if descriptor_sha != preparation.get("descriptorInventorySha256"):
        raise PackagedReplayError("descriptor inventory digest changed; rerun preparation")
    descriptor_inventory = validate_descriptor_inventory(descriptor_path)
    source_revision, dirty, status_lines = git_provenance(repo_root, allow_dirty=allow_dirty)
    if preparation.get("sourceRevision") != source_revision:
        raise PackagedReplayError("prepared revision does not match current revision; rerun preparation")
    if preparation.get("workingTreeClean") is True and dirty:
        raise PackagedReplayError("working tree changed after preparation; rerun preparation")
    return {
        "jar": jar,
        "jarSha256": preparation["jarSha256"],
        "fixture": fixture,
        "fixtureDigests": fixture_digests,
        "descriptorInventory": descriptor_inventory,
        "descriptorInventorySha256": descriptor_sha,
        "sourceRevision": source_revision,
        "dirty": dirty,
        "statusLines": status_lines,
    }


def validate_isolation(isolator: str) -> list[str]:
    prefix = [isolator, "--user", "--map-current-user", "--net", "--"]
    try:
        result = run_command([*prefix, "true"], Path.cwd(), timeout=30)
    except (OSError, subprocess.TimeoutExpired, PackagedReplayError) as error:
        raise IsolationError(
            f"network isolation unavailable via {isolator}: {error}; refusing online replay"
        ) from error
    if result.returncode != 0:
        raise IsolationError(
            f"network isolation unavailable via {isolator}; refusing online replay: "
            f"{command_output(result).strip()}"
        )
    return prefix


def cli_args(case_name: str, inputs: Path, results: Path) -> list[str]:
    settings = CASES[case_name]
    return [
        f"--trading.market-data.start={settings['start']}",
        f"--trading.market-data.end={settings['end']}",
        f"--trading.market-data.csv-path={inputs / 'bars.csv'}",
        f"--trading.market-data.instrument-metadata-path={inputs / 'instruments.yaml'}",
        f"--trading.market-data.calendar-path={inputs / 'calendar.yaml'}",
        "--trading.market-data.contract-id=MNQ-SYNTHETIC",
        f"--trading.market-data.timeframes={settings['timeframes']}",
        f"--trading.market-data.calendar-revision={settings['revision']}",
        f"--trading.market-data.results-directory={results}",
        f"--trading.strategies.enabled-profile-ids={settings['profiles']}",
        *BACKTESTING_ARGS,
    ]


def copy_inputs(source: Path, destination: Path) -> dict[str, str]:
    destination.mkdir(parents=True, exist_ok=True)
    digests: dict[str, str] = {}
    for name in ("bars.csv", "instruments.yaml", "calendar.yaml"):
        target = destination / name
        shutil.copyfile(source / name, target)
        digests[name] = sha256_file(target)
    return digests


def parse_csv(path: Path) -> list[dict[str, str]]:
    with path.open(encoding="utf-8", newline="") as stream:
        return list(csv.DictReader(stream))


def parse_jsonl(path: Path) -> list[object]:
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line]


def logical_records(run_dir: Path) -> dict[str, object]:
    return {
        "signals": parse_csv(run_dir / "signals.csv"),
        "rejectedSignals": parse_csv(run_dir / "rejected-signals.csv"),
        "orders": parse_csv(run_dir / "orders.csv"),
        "fills": parse_csv(run_dir / "fills.csv"),
        "trades": parse_csv(run_dir / "trades.csv"),
        "equityCurve": parse_csv(run_dir / "equity-curve.csv"),
        "events": parse_jsonl(run_dir / "events.jsonl"),
    }


def compare_artifact_directories(first: Path, second: Path) -> dict[str, bool]:
    all_equal = True
    for name in NINE_ARTIFACTS:
        left = first / name
        right = second / name
        if not left.is_file() or not right.is_file():
            raise PackagedReplayError(f"missing paired artifact {name} in {first} or {second}")
        if left.read_bytes() != right.read_bytes():
            all_equal = False
            raise PackagedReplayError(
                f"paired artifact mismatch for {name}: {sha256_file(left)} != {sha256_file(right)}"
            )
    logical_equal = logical_records(first) == logical_records(second)
    if not logical_equal:
        raise PackagedReplayError(f"paired logical records differ for {first} and {second}")
    return {"allNineArtifactsEqual": all_equal, "logicalRecordsEqual": logical_equal}


def assert_known_answer(case_name: str, run_dir: Path, manifest: dict, result: dict) -> None:
    expected_hash = EXPECTED_HASHES.get(case_name)
    if expected_hash is None:
        raise PackagedReplayError(f"missing expected canonical hash for {case_name}")
    if result.get("canonicalHash") != expected_hash:
        raise PackagedReplayError(
            f"{case_name} canonicalHash {result.get('canonicalHash')} != {expected_hash}"
        )
    if case_name == "ttfm-only":
        assert_ttfm_answer(run_dir, manifest, result)
    elif case_name == "combined-same-direction":
        assert_ttfm_answer(run_dir, manifest, result)
        rejected = parse_csv(run_dir / "rejected-signals.csv")
        rejected_jadecap = [row for row in rejected if row["profile_id"] == JADECAP_PROFILE]
        if len(rejected_jadecap) != 1 or rejected_jadecap[0]["stage"] != "ARBITRATION":
            raise PackagedReplayError(f"combined rejection mismatch: {rejected_jadecap}")
        if "lower priority" not in rejected_jadecap[0]["reason"]:
            raise PackagedReplayError(f"combined rejection reason mismatch: {rejected_jadecap[0]}")
        rejected_intent = rejected_jadecap[0]["intent_id"]
        if any(row["intent_id"] == rejected_intent for row in parse_csv(run_dir / "orders.csv")):
            raise PackagedReplayError("combined rejected JadeCap intent created an order")
        if set(manifest["enabledProfileIds"]) != {TTFM_PROFILE, JADECAP_PROFILE}:
            raise PackagedReplayError(f"combined profiles mismatch: {manifest['enabledProfileIds']}")
        if set(manifest["capabilityBindings"]) <= set():
            raise PackagedReplayError("combined missing capability bindings")
        if not any(
            value == "jadecap-detectors" for value in manifest["capabilityBindings"].values()
        ):
            raise PackagedReplayError(f"combined missing JadeCap binding: {manifest['capabilityBindings']}")
    elif case_name == "jadecap-bullish":
        assert_jadecap_answer(run_dir, manifest, result)
    else:
        raise PackagedReplayError(f"unknown known-answer case: {case_name}")


def assert_ttfm_answer(run_dir: Path, manifest: dict, result: dict) -> None:
    if manifest.get("status") != "COMPLETED":
        raise PackagedReplayError("TTFM manifest is not COMPLETED")
    if result.get("closedTradeCount") != 1 or result.get("netPnl") != -4.30:
        raise PackagedReplayError(f"TTFM result mismatch: {result}")
    if result.get("finalEquity") != 9995.70 or result.get("fees") != 0.80:
        raise PackagedReplayError(f"TTFM equity/cost mismatch: {result}")
    trades = parse_csv(run_dir / "trades.csv")
    if len(trades) != 1 or trades[0]["entry_price"] != "21500.25" or trades[0]["exit_price"] != "21498.75":
        raise PackagedReplayError(f"TTFM trade answer mismatch: {trades}")
    if len(parse_csv(run_dir / "fills.csv")) != 2 or len(parse_csv(run_dir / "orders.csv")) != 4:
        raise PackagedReplayError("TTFM fill/order count mismatch")


def assert_jadecap_answer(run_dir: Path, manifest: dict, result: dict) -> None:
    if manifest.get("status") != "COMPLETED":
        raise PackagedReplayError("JadeCap manifest is not COMPLETED")
    if result.get("closedTradeCount") != 1:
        raise PackagedReplayError(f"JadeCap result mismatch: {result}")
    fills = parse_csv(run_dir / "fills.csv")
    if len(fills) != 2:
        raise PackagedReplayError(f"JadeCap fill count mismatch: {len(fills)}")
    if [(row["role"], row["fill_price"]) for row in fills] != [
        ("ENTRY", "100.00"),
        ("EXIT", "99.75"),
    ]:
        raise PackagedReplayError(f"JadeCap fill answer mismatch: {fills}")
    if [new_row["fee"] for new_row in fills] != ["0.40", "0.40"]:
        raise PackagedReplayError(f"JadeCap fee mismatch: {fills}")
    trades = parse_csv(run_dir / "trades.csv")
    if len(trades) != 1:
        raise PackagedReplayError(f"JadeCap trade count mismatch: {trades}")
    if (
        trades[0]["entry_price"] != "100.00"
        or trades[0]["exit_price"] != "99.75"
        or trades[0]["net_pnl"] != "-1.80"
        or trades[0]["exit_reason"] != "MANAGEMENT_EXIT"
    ):
        raise PackagedReplayError(f"JadeCap trade answer mismatch: {trades}")
    signals = parse_csv(run_dir / "signals.csv")
    if len(signals) != 1 or signals[0]["direction"] != "LONG":
        raise PackagedReplayError(f"JadeCap signal mismatch: {signals}")
    if signals[0]["entry_policy"] != "RESTING_LIMIT" or signals[0]["entry_price"] != "100.00":
        raise PackagedReplayError(f"JadeCap entry geometry mismatch: {signals}")
    if signals[0]["stop_price"] != "96.75" or signals[0]["target_price"] != "109.75":
        raise PackagedReplayError(f"JadeCap protective geometry mismatch: {signals}")
    events = parse_jsonl(run_dir / "events.jsonl")
    event_types = [event.get("type") for event in events if isinstance(event, dict)]
    if "TARGET_MODIFIED" not in event_types:
        raise PackagedReplayError("JadeCap missing TARGET_MODIFIED event")
    if not any(
        isinstance(event, dict)
        and event.get("type") == "STRATEGY_DECISION"
        and "PARENT_EXTREME_TOUCHED" in str(event.get("detail", ""))
        for event in events
    ):
        raise PackagedReplayError("JadeCap missing parent-extreme exit decision")
    if not any(
        isinstance(event, dict)
        and event.get("type") == "EXIT_REQUESTED"
        and "MANAGEMENT_EXIT" in str(event.get("detail", ""))
        for event in events
    ):
        raise PackagedReplayError("JadeCap missing management exit request")
    if set(manifest["enabledProfileIds"]) != {JADECAP_PROFILE}:
        raise PackagedReplayError(f"JadeCap profile mismatch: {manifest['enabledProfileIds']}")


def invoke_run(
    case_name: str,
    run_dir: Path,
    jar: Path,
    inputs: Path,
    results: Path,
    isolation_prefix: list[str],
    java: str,
    env: dict[str, str] | None = None,
) -> dict[str, object]:
    args = cli_args(case_name, inputs, results)
    command = [*isolation_prefix, java, "-jar", str(jar), *args]
    result = run_command(command, Path.cwd(), timeout=300, env=env)
    (run_dir / "stdout.log").write_text(result.stdout or "", encoding="utf-8")
    (run_dir / "stderr.log").write_text(result.stderr or "", encoding="utf-8")
    invocation = {
        "command": command,
        "arguments": args,
        "environment": environment_provenance(),
        "exitCode": result.returncode,
        "stdoutSha256": sha256_file(run_dir / "stdout.log"),
        "stderrSha256": sha256_file(run_dir / "stderr.log"),
    }
    write_json(run_dir / "invocation.json", invocation)
    if result.returncode != 0:
        raise PackagedReplayError(
            f"{case_name} run failed with exit {result.returncode}: {command_output(result)[-4000:]}"
        )
    if "ReplayCompleted" not in (result.stdout or ""):
        raise PackagedReplayError(f"{case_name} stdout missing ReplayCompleted: {result.stdout[-2000:]}")
    run_dirs = sorted(
        path for path in results.glob("run-*")
        if path.is_dir() and (path / "run-manifest.json").is_file()
    )
    if len(run_dirs) != 1:
        raise PackagedReplayError(f"{case_name} expected one completed run directory, found {run_dirs}")
    allocated = run_dirs[0]
    if set(path.name for path in allocated.iterdir()) != EXPECTED_ARTIFACTS:
        raise PackagedReplayError(
            f"{case_name} artifact inventory mismatch: {sorted(path.name for path in allocated.iterdir())}"
        )
    legacy = results / "manifest.json"
    if legacy.exists():
        raise PackagedReplayError(f"{case_name} produced legacy manifest.json")
    return {
        "invocation": invocation,
        "allocatedRunDirectory": allocated.name,
        "runPath": str(allocated),
        "artifacts": {name: sha256_file(allocated / name) for name in NINE_ARTIFACTS},
        "manifest": json.loads((allocated / "run-manifest.json").read_text(encoding="utf-8")),
        "result": json.loads((allocated / "backtest-results.json").read_text(encoding="utf-8")),
    }


def file_digests(path: Path) -> dict[str, str]:
    return {name: sha256_file(path / name) for name in ("bars.csv", "instruments.yaml", "calendar.yaml")}


def validate_descriptor_inventory(path: Path) -> dict:
    if not path.is_file():
        raise PackagedReplayError(f"descriptor inventory missing: {path}")
    document = json.loads(path.read_text(encoding="utf-8"))
    analyses = document.get("analysisProviders", [])
    strategies = document.get("strategyProfiles", [])
    provider_ids = {item.get("providerId") for item in analyses}
    profile_ids = {item.get("profileId") for item in strategies}
    if not {"jadecap-detectors", "ttfm-detectors"} <= provider_ids:
        raise PackagedReplayError(f"descriptor inventory missing analysis providers: {provider_ids}")
    if not {TTFM_PROFILE, JADECAP_PROFILE} <= profile_ids:
        raise PackagedReplayError(f"descriptor inventory missing strategy profiles: {profile_ids}")
    for item in analyses:
        if not {"providerId", "providerVersion", "apiVersion", "providedCapabilities", "requiredCapabilities"} <= set(item):
            raise PackagedReplayError(f"incomplete analysis descriptor: {item}")
    for item in strategies:
        if not {"profileId", "providerVersion", "apiVersion", "priority", "requiredCapabilities"} <= set(item):
            raise PackagedReplayError(f"incomplete strategy descriptor: {item}")
    return document


def validate_provenance_document(document: dict) -> None:
    required_top = {
        "sourceRevision",
        "workingTreeClean",
        "developmentTrial",
        "executable",
        "preparation",
        "descriptorInventory",
        "descriptorInventorySha256",
        "isolation",
        "environment",
        "expectedArtifacts",
        "cases",
        "allSixRunsRequired",
    }
    if not required_top <= set(document):
        raise PackagedReplayError(
            f"evidence missing top-level provenance: {sorted(required_top - set(document))}"
        )
    if not isinstance(document["workingTreeClean"], bool) or not isinstance(
        document["developmentTrial"], bool
    ):
        raise PackagedReplayError("working-tree provenance flags must be booleans")
    if not document["workingTreeClean"] and not document["developmentTrial"]:
        raise PackagedReplayError("evidence was produced from a dirty working tree")
    source_revision = document["sourceRevision"]
    if not isinstance(source_revision, str) or not re.fullmatch(
        r"[0-9a-f]{40}", source_revision
    ):
        raise PackagedReplayError("source revision must be a 40-character git SHA")
    executable = document["executable"]
    for field in ("path", "jarSha256", "java", "javaVersion", "mavenVersion"):
        if not executable.get(field):
            raise PackagedReplayError(f"executable provenance missing {field}")
    jar_path = Path(executable["path"])
    if not jar_path.is_file():
        raise PackagedReplayError(f"recorded executable missing: {jar_path}")
    if not re.fullmatch(r"[0-9a-f]{64}", executable["jarSha256"]):
        raise PackagedReplayError("jarSha256 must be a lowercase SHA-256 digest")
    if sha256_file(jar_path) != executable["jarSha256"]:
        raise PackagedReplayError("recorded executable digest does not match file")
    if executable["jarSha256"] != document["preparation"].get("jarSha256"):
        raise PackagedReplayError("executable digest does not match preparation")
    if document.get("descriptorInventorySha256") != document["preparation"].get(
        "descriptorInventorySha256"
    ):
        raise PackagedReplayError("descriptor inventory digest does not match preparation")
    environment = document["environment"]
    if environment.get("mode") != "pinned-minimal-child-environment":
        raise PackagedReplayError("missing pinned child environment provenance")
    if environment.get("pinnedVariables") != PINNED_ENV:
        raise PackagedReplayError("pinned child environment does not match expected policy")
    if not isinstance(environment.get("strippedAmbientVariables"), list):
        raise PackagedReplayError("missing stripped ambient environment names")
    isolation = document.get("isolation", {})
    if isolation.get("verified") is not True or not isolation.get("commandPrefix"):
        raise PackagedReplayError("network isolation was not verified")
    if set(document["cases"]) != set(CASES):
        raise PackagedReplayError(f"evidence cases mismatch: {sorted(document['cases'])}")
    for case_name, case in document["cases"].items():
        fixture_files = case.get("fixtureFiles")
        if not isinstance(fixture_files, dict):
            raise PackagedReplayError(f"{case_name} missing fixture file digests")
        for label in ("a", "b"):
            run = case["runs"][label]
            for field in (
                "invocation",
                "inputDigests",
                "fixtureId",
                "fixtureSource",
                "manifest",
                "result",
                "artifacts",
                "allocatedRunDirectory",
            ):
                if field not in run:
                    raise PackagedReplayError(f"{case_name} run {label} missing {field}")
            if len(run["invocation"].get("arguments", [])) == 0:
                raise PackagedReplayError(f"{case_name} run {label} missing arguments")
            if run["inputDigests"] != fixture_files:
                raise PackagedReplayError(f"{case_name} run {label} input digest mismatch")
            manifest = run["manifest"]
            if not manifest.get("configurationSha256") or not manifest.get("semanticConfiguration"):
                raise PackagedReplayError(f"{case_name} run {label} missing configuration identity")
            if not manifest.get("capabilityBindings") or not manifest.get("enabledProfileIds"):
                raise PackagedReplayError(f"{case_name} run {label} missing bindings/profiles")
            if not manifest.get("strategyApiVersions") or not manifest.get("providerApiVersions"):
                raise PackagedReplayError(f"{case_name} run {label} missing API versions")
            if set(run["artifacts"]) != EXPECTED_ARTIFACTS:
                raise PackagedReplayError(f"{case_name} run {label} artifact inventory mismatch")
            if manifest.get("conflictPolicy") != "REJECT_OPPOSING":
                raise PackagedReplayError(f"{case_name} run {label} unexpected conflict policy")
            if manifest.get("ambiguousExitPolicy") != "STOP_FIRST":
                raise PackagedReplayError(f"{case_name} run {label} unexpected ambiguity policy")
            if manifest.get("limitFillPolicy") != "STRICT_TRADE_THROUGH":
                raise PackagedReplayError(f"{case_name} run {label} unexpected limit policy")
            if manifest.get("endOfDataPolicy") != "MARK_OPEN_AND_FLAG":
                raise PackagedReplayError(f"{case_name} run {label} unexpected end-of-data policy")
        pair = case.get("pairComparison", {})
        for field in (
            "allNineArtifactsEqual",
            "logicalRecordsEqual",
            "canonicalHashEqual",
            "configurationSha256Equal",
        ):
            if pair.get(field) is not True:
                raise PackagedReplayError(f"{case_name} pair comparison invalid: {field}")
        if len(pair.get("allocatedRunNumbers", [])) != 2:
            raise PackagedReplayError(f"{case_name} pair comparison missing run numbers")
    if not document["descriptorInventory"].get("analysisProviders") or not document[
        "descriptorInventory"
    ].get("strategyProfiles"):
        raise PackagedReplayError("descriptor inventory incomplete")


def replay(
    prepared_dir: Path,
    output_dir: Path,
    repo_root: Path,
    allow_dirty: bool,
    isolator: str,
    java: str,
    force: bool = False,
) -> None:
    prepared_dir = prepared_dir.resolve()
    output_dir = output_dir.resolve()
    preparation = json.loads((prepared_dir / "preparation.json").read_text(encoding="utf-8"))
    prepared = verify_prepared_inputs(preparation, repo_root, allow_dirty=allow_dirty)
    jar = prepared["jar"]
    p4_fixture = repo_root / "data/synthetic/p4-replay"
    jadecap_fixture = prepared["fixture"]
    p4_digests = verify_digest_file(p4_fixture)
    jadecap_digests = prepared["fixtureDigests"]
    descriptor_inventory = prepared["descriptorInventory"]
    source_revision = prepared["sourceRevision"]
    dirty = prepared["dirty"]
    isolation_prefix = validate_isolation(isolator)
    prepare_output_directory(output_dir, repo_root, force=force, label="output directory")
    pinned_env = replay_environment()
    java_version = command_output(
        run_command([java, "-version"], repo_root, env=pinned_env)
    ).strip()
    maven_version = preparation.get("mavenVersion", "")
    cases_evidence: dict[str, object] = {}
    for case_name in CASES:
        case_dir = output_dir / case_name
        case_dir.mkdir(parents=True)
        fixture = p4_fixture if CASES[case_name]["fixture"] == "p4" else jadecap_fixture
        fixture_digests = p4_digests if CASES[case_name]["fixture"] == "p4" else jadecap_digests
        pair_evidence: list[dict[str, object]] = []
        runs: dict[str, dict[str, object]] = {}
        for label, run_name, occupied in (("a", "pair-a", False), ("b", "pair-b", True)):
            pair_dir = case_dir / run_name
            inputs = pair_dir / ("inputs" if label == "a" else "relocated/inputs")
            results = pair_dir / "results"
            results.mkdir(parents=True)
            if occupied:
                (results / "run-0001").mkdir()
            digests = copy_inputs(fixture, inputs)
            if digests != {
                name: fixture_digests[name]
                for name in ("bars.csv", "instruments.yaml", "calendar.yaml")
            }:
                raise PackagedReplayError(f"{case_name} copied input digest mismatch")
            evidence = invoke_run(
                case_name,
                pair_dir,
                jar,
                inputs,
                results,
                isolation_prefix,
                java,
                pinned_env,
            )
            expected_run = "run-0002" if occupied else "run-0001"
            if evidence["allocatedRunDirectory"] != expected_run:
                raise PackagedReplayError(
                    f"{case_name} pair {label} allocated {evidence['allocatedRunDirectory']}, expected {expected_run}"
                )
            manifest = evidence["manifest"]
            for name in ("bars.csv", "instruments.yaml", "calendar.yaml"):
                expected_key = {
                    "bars.csv": "csvSha256",
                    "instruments.yaml": "instrumentMetadataSha256",
                    "calendar.yaml": "calendarSha256",
                }[name]
                if manifest[expected_key] != digests[name]:
                    raise PackagedReplayError(
                        f"{case_name} manifest input digest mismatch for {name}"
                    )
            if manifest.get("calendarVersion") != CASES[case_name]["revision"]:
                raise PackagedReplayError(f"{case_name} manifest calendar revision mismatch")
            configuration_sha = manifest.get("configurationSha256", "")
            if len(configuration_sha) != 64 or any(
                character not in "0123456789abcdef" for character in configuration_sha
            ):
                raise PackagedReplayError(f"{case_name} missing configurationSha256")
            semantic_configuration = manifest.get("semanticConfiguration")
            if not isinstance(semantic_configuration, str) or not semantic_configuration:
                raise PackagedReplayError(
                    f"{case_name} semanticConfiguration must be a nonempty string"
                )
            if sha256_text(semantic_configuration) != configuration_sha:
                raise PackagedReplayError(
                    f"{case_name} configurationSha256 does not match semanticConfiguration"
                )
            manifest_policy_fields = (
                "enabledProfileIds",
                "strategyApiVersions",
                "providerApiVersions",
                "capabilityBindings",
                "conflictPolicy",
                "ambiguousExitPolicy",
                "limitFillPolicy",
                "endOfDataPolicy",
                "priceReference",
                "costModelVersion",
                "policyVersion",
            )
            for field in manifest_policy_fields:
                if field not in manifest:
                    raise PackagedReplayError(f"{case_name} manifest missing provenance field {field}")
            provider_apis = {
                item["apiVersion"] for item in descriptor_inventory["analysisProviders"]
            }
            strategy_apis = {
                item["apiVersion"] for item in descriptor_inventory["strategyProfiles"]
            }
            if not set(manifest["providerApiVersions"]) <= provider_apis:
                raise PackagedReplayError(f"{case_name} provider API versions absent from inventory")
            if not set(manifest["strategyApiVersions"]) <= strategy_apis:
                raise PackagedReplayError(f"{case_name} strategy API versions absent from inventory")
            known_provider_ids = {
                item["providerId"] for item in descriptor_inventory["analysisProviders"]
            }
            if not set(manifest["capabilityBindings"].values()) <= known_provider_ids:
                raise PackagedReplayError(f"{case_name} binding references unknown provider")
            assert_known_answer(case_name, Path(evidence["runPath"]), manifest, evidence["result"])
            evidence["inputDigests"] = digests
            evidence["fixtureId"] = CASES[case_name]["fixtureId"]
            evidence["fixtureSource"] = CASES[case_name]["fixtureSource"]
            evidence["profileId"] = CASES[case_name]["profiles"]
            evidence["knownAnswer"] = "PASS"
            runs[label] = evidence
            pair_evidence.append(evidence)
        first_run = Path(runs["a"]["runPath"])
        second_run = Path(runs["b"]["runPath"])
        comparison = compare_artifact_directories(first_run, second_run)
        first_manifest = runs["a"]["manifest"]
        second_manifest = runs["b"]["manifest"]
        configuration_equal = first_manifest.get(
            "configurationSha256"
        ) == second_manifest.get("configurationSha256")
        if not configuration_equal:
            raise PackagedReplayError(f"{case_name} paired configuration digest differs")
        canonical_equal = runs["a"]["result"].get("canonicalHash") == runs["b"]["result"].get(
            "canonicalHash"
        )
        if not canonical_equal:
            raise PackagedReplayError(f"{case_name} paired canonical hash differs")
        cases_evidence[case_name] = {
            "fixtureId": CASES[case_name]["fixtureId"],
            "fixtureSource": CASES[case_name]["fixtureSource"],
            "fixtureFiles": {
                name: fixture_digests[name]
                for name in ("bars.csv", "instruments.yaml", "calendar.yaml")
            },
            "runs": {"a": runs["a"], "b": runs["b"]},
            "pairComparison": {
                **comparison,
                "canonicalHashEqual": canonical_equal,
                "configurationSha256Equal": configuration_equal,
                "allocatedRunNumbers": [
                    runs["a"]["allocatedRunDirectory"],
                    runs["b"]["allocatedRunDirectory"],
                ],
            },
            "knownAnswer": "PASS",
        }
        print(
            f"{case_name}: PASS a={runs['a']['allocatedRunDirectory']} "
            f"b={runs['b']['allocatedRunDirectory']} hash={runs['a']['result']['canonicalHash']}"
        )

    evidence_document = {
        "schemaVersion": "p6-packaged-replay-evidence-v1",
        "sourceRevision": source_revision,
        "workingTreeClean": not dirty,
        "developmentTrial": allow_dirty,
        "workingTreeStatus": prepared["statusLines"],
        "executable": {
            "path": str(jar),
            "jarSha256": prepared["jarSha256"],
            "java": java,
            "javaVersion": java_version,
            "mavenVersion": maven_version,
        },
        "preparation": preparation,
        "descriptorInventory": descriptor_inventory,
        "descriptorInventorySha256": prepared["descriptorInventorySha256"],
        "isolation": {
            "mode": "unshare-network-namespace",
            "commandPrefix": isolation_prefix,
            "verified": True,
        },
        "environment": environment_provenance(),
        "expectedArtifacts": NINE_ARTIFACTS,
        "cases": cases_evidence,
        "allSixRunsRequired": True,
    }
    validate_provenance_document(evidence_document)
    write_json(output_dir / "evidence.json", evidence_document)
    checksum = sha256_file(output_dir / "evidence.json")
    (output_dir / "evidence.json.sha256").write_text(
        f"{checksum}  evidence.json\n", encoding="utf-8"
    )
    print(f"Evidence: {output_dir / 'evidence.json'} sha256={checksum}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)
    prepare_parser = subparsers.add_parser("prepare", help="build JAR and export deterministic fixtures")
    prepare_parser.add_argument("--repo-root", type=Path, default=repo_root_from_script())
    prepare_parser.add_argument(
        "--artifacts-dir", type=Path, default=Path("target/p6-evaluation/prepared")
    )
    prepare_parser.add_argument("--skip-build", action="store_true")
    prepare_parser.add_argument("--force", action="store_true")
    prepare_parser.add_argument("--allow-dirty", action="store_true")
    replay_parser = subparsers.add_parser("replay", help="run the six isolated packaged replays")
    replay_parser.add_argument("--prepared-dir", type=Path, required=True)
    replay_parser.add_argument("--output-dir", type=Path, required=True)
    replay_parser.add_argument("--repo-root", type=Path, default=repo_root_from_script())
    replay_parser.add_argument("--allow-dirty", action="store_true")
    replay_parser.add_argument("--force", action="store_true")
    replay_parser.add_argument("--network-isolator", default="unshare")
    replay_parser.add_argument("--java", default="java")
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            prepare(
                args.repo_root.resolve(),
                args.artifacts_dir,
                args.skip_build,
                force=args.force,
                allow_dirty=args.allow_dirty,
            )
        else:
            replay(
                args.prepared_dir,
                args.output_dir,
                args.repo_root.resolve(),
                args.allow_dirty,
                args.network_isolator,
                args.java,
                force=args.force,
            )
    except PackagedReplayError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
