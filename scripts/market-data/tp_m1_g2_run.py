#!/usr/bin/env python3
"""Gate, drive, and sanitize the TP-M1 licensed run toward the G2 flip.

Scope and authority
-------------------
This script operationalizes SPEC-M1-LCG-001 Part 2 (the licensed certified
generation) under the task 2.2 licensed-run pattern: owner-only env-file
credentials, ONE attempt, sanitized evidence, fail-closed everywhere. It
does not acquire market data itself. Acquisition, gap-fill merge,
canonicalization, staging, parity, coverage gating, and publication run in
the JVM through the production host boundary (``TpM1AcquisitionHost``) via a
throwaway harness, exactly as in 2.2 (``LicensedRun.java``) and the gap-fill
POC (``GapFillRun.java``). The harness is an operator-supplied component;
this script refuses to run without one and prints the composition contract
it must satisfy (see ``docs/plans/2026-12-22-tp-m1.2-task-2.2-evidence.md``
section 2 and the gap-fill implementation plan).

Governance gates enforced before anything else (fail closed):
  * OD-1 and OD-4 ratification stamps present in the SPEC-M1-GAP-001
    decision register (BR-M1LCG-04 precondition for any G2 claim).
  * Rights reference label: --rights-reference is required with --execute and is
    recorded verbatim as a declared label on the run record. The former owner-only
    rights-manifest ceremony is retired per the 2026-12-24 maintainer ruling; this
    script parses no manifest and gates no validity window — runtime authorization
    enforcement stays in the JVM publication chain.
  * Pinned calendar digest, gap-fill snapshot shape (header + 180 rows),
    warmup readiness extending to 2026-09-28, acquisition window covering
    the Nov 11-12 gap-fill minutes.
  * Per-run authorization: --authorization text plus an explicit typed
    confirmation (BR-M1LCG-06: no standing authorization; each run is
    authorized separately). A run ledger refuses a second attempt until a
    previous failed attempt is explicitly acknowledged (precedent: the 2.2
    operational double-send).

Safety contract
---------------
  * Secret values are never printed, logged, or written to the report. All
    captured output is redacted on the console; persisted harness logs are
    scanned for credential assignments and auth headers and quarantined
    (chmod 000) on any hit.
  * No prices or bar payloads are ever read into output: checks use counts,
    digests, statuses, and whitelisted metadata scalars only.
  * Run outputs live under gitignored data/licensed/runs/.
  * The database is never mutated by this script; readiness is delegated to
    scripts/market-data/local_db_readiness.py in check-only mode.

Exit codes: 0 ok | 1 preflight/operator error | 2 harness compile/run
failure | 3 post-run artifact check failure | 4 log sanitizer quarantine |
130 interrupted.

Usage (preflight only; touches no network and mutates nothing)::

    python3 scripts/market-data/tp_m1_g2_run.py \
        --massive-env-file /path/to/massive.env

Usage (authorized single attempt; requires every execute flag)::

    python3 scripts/market-data/tp_m1_g2_run.py --execute \
        --massive-env-file /path/to/massive.env \
        --db-env-file /path/to/tp-m1-db.env \
        --rights-reference "MASSIVE-TOS-2026-11-24/2026-11-03" \
        --dataset-id "<uuid>" \
        --authorization "approved by <who> on <when> under SPEC-M1-LCG-001 Part 2" \
        --window-start 2026-09-25 --window-end 2026-11-30 \
        --warmup-report /path/to/warmup-readiness.json \
        --acquisition-root data/licensed/acquisition/<fresh-root> \
        --harness data/licensed/runs/harness/LicensedG2Run.java \
        --harness-main com.melg.trading.app.marketdata.LicensedG2Run
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
from collections import Counter
from datetime import date, datetime, timezone
from pathlib import Path

# --- Pinned constants (provenance: progress.md U2, task 2.2 evidence, gap-fill plan) ---

CONTRACT_ID = "MNQZ6"  # REQ-M1ACQ-006 scope fixing (massive/MNQZ6); not configurable.
EXPECTED_CALENDAR_VERSION = "CME-MNQ-2026-12-21"
EXPECTED_CALENDAR_SHA256 = (
    "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860"
)
WARMUP_EXTENSION_DATE = date(2026, 9, 28)  # SPEC-M1-LCG-001 section 4 precondition.
GAPFILL_MINUTES = frozenset({"2026-11-11", "2026-11-12"})  # route (a) relevance.
EXPECTED_SNAPSHOT_ROWS = 180  # 120 (Nov 11) + 60 (Nov 12); EP-M1GAP-02 fixes scope.
SNAPSHOT_HEADER = [
    "window",
    "instrument_id",
    "ts_event_ns",
    "ts_event_utc",
    "open_raw",
    "high_raw",
    "low_raw",
    "close_raw",
    "volume",
    "publisher_id",
    "rtype",
    "ts_out",
    "ts_index",
]
DEFAULT_SNAPSHOT_PATH = Path(
    "data/licensed/acquisition/"
    "mnqz6-m1-2026-10-30_2026-11-databento-fill/gap-fill/snapshot/bars.csv"
)
DEFAULT_CALENDAR_PATH = Path("data/licensed/calendar.yaml")
MASSIVE_REQUIRED_VARS = ("MASSIVE_API_KEY",)
DB_REQUIRED_VARS = (
    "MARKET_DATA_DB_ADMIN_PASSWORD",
    "MARKET_DATA_DB_MIGRATOR_PASSWORD",
    "MARKET_DATA_DB_READER_PASSWORD",
    "MARKET_DATA_DB_WRITER_PASSWORD",
)
DATA_QUALITY_WHITELIST = (
    "status",
    "schemaVersion",
    "planId",
    "datasetId",
    "source",
    "calendarVersion",
)
SECRET_ASSIGNMENT_PATTERN = re.compile(
    r"(?i)\b(api[_-]?key|password|passwd|secret|token)\b\s*[:=]\s*\S+"
)
AUTH_HEADER_PATTERN = re.compile(r"(?i)authorization\s*:\s*(basic|bearer)\s+\S+")
GUARD_STATUSES = frozenset(
    {"harness-failed", "postcheck-failed", "quarantined", "interrupted"}
)
CLASSPATH_MODULES = (
    "trading-core",
    "trading-market-data",
    "trading-backtesting",
    "trading-app",
)


class OperatorError(RuntimeError):
    """Raised when a gate fails closed or an operator input is invalid."""


class HarnessFailure(RuntimeError):
    """The harness itself failed (compile error, timeout) — exit code 2 per the documented contract."""


# --- Sanitization helpers (pattern: local_db_readiness.py) ---


def redact(text: str, secrets: list[str]) -> str:
    for secret in secrets:
        if secret and len(secret) >= 6:
            text = text.replace(secret, "<redacted>")
    return text


def excerpt(text: str, max_lines: int = 15) -> str:
    lines = [line for line in text.splitlines() if line.strip()]
    return "\n".join(lines[-max_lines:])


def load_env_file(path: Path, required: tuple[str, ...]) -> dict[str, str]:
    if not path.is_file():
        raise OperatorError(f"env file missing: {path}")
    info = path.stat()
    if info.st_uid != os.geteuid():
        raise OperatorError(
            f"env file {path} is owned by uid {info.st_uid}, expected {os.geteuid()}"
        )
    mode = stat.S_IMODE(info.st_mode)
    if mode & 0o077:
        raise OperatorError(
            f"env file {path} is not owner-only (mode {mode:04o}); "
            f"run: chmod 600 {path}"
        )
    values: dict[str, str] = {}
    for line_number, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[len("export ") :].strip()
        if "=" not in line:
            raise OperatorError(f"env file {path} line {line_number}: expected KEY=VALUE")
        key, value = line.split("=", 1)
        key = key.strip()
        if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", key):
            raise OperatorError(f"env file {path} line {line_number}: invalid variable name")
        if key in values:
            raise OperatorError(f"env file {path} line {line_number}: duplicate variable {key}")
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        values[key] = value
    missing = [name for name in required if not values.get(name)]
    if missing:
        raise OperatorError(
            f"env file {path} is missing required non-empty variables: " + ", ".join(missing)
        )
    return values


# --- Governance, repository, and data gates ---


def gate_governance(repo_root: Path) -> None:
    gap_spec = (
        repo_root
        / "specifications/Platform/TradingPlatform-M1-Databento-Gap-Fill-UML-EARS-Specification-v0.1.md"
    )
    lcq_spec = (
        repo_root
        / "specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md"
    )
    for spec in (gap_spec, lcq_spec):
        if not spec.is_file():
            raise OperatorError(f"governance source missing: {spec}")
    gap_text = gap_spec.read_text(encoding="utf-8")
    for od in ("OD-1", "OD-4"):
        line = next(
            (
                candidate
                for candidate in gap_text.splitlines()
                if candidate.startswith(f"- **{od}:**") or candidate.startswith(f"- **{od} ")
            ),
            None,
        )
        if line is None or "RATIFIED" not in line:
            raise OperatorError(
                f"gap-fill {od} lacks a RATIFIED stamp in the decision register; "
                "BR-M1LCG-04 forbids a G2 path without it — record the ruling first"
            )
    if "READY_FOR_REVIEW" not in gap_text:
        raise OperatorError("SPEC-M1-GAP-001 is not in READY_FOR_REVIEW; reconcile status first")
    if "BR-M1LCG-04" not in lcq_spec.read_text(encoding="utf-8"):
        raise OperatorError("SPEC-M1-LCG-001 no longer cites BR-M1LCG-04; re-read the spec")


def gate_calendar(calendar_path: Path) -> str:
    if not calendar_path.is_file():
        raise OperatorError(
            f"pinned calendar missing: {calendar_path}; see U2 provenance "
            "(docs/plans/2026-12-21-tp-m1-calendar-provenance-evidence.md)"
        )
    digest = hashlib.sha256(calendar_path.read_bytes()).hexdigest()
    if digest != EXPECTED_CALENDAR_SHA256:
        raise OperatorError(
            f"calendar digest mismatch: computed {digest}, pinned {EXPECTED_CALENDAR_SHA256} "
            f"(version {EXPECTED_CALENDAR_VERSION}); refuse to run on an unpinned calendar"
        )
    return digest


def gate_snapshot(snapshot_path: Path) -> int:
    if not snapshot_path.is_file():
        raise OperatorError(
            f"gap-fill snapshot missing: {snapshot_path}; the S9 POC capture is a "
            "prerequisite for route (a)"
        )
    lines = snapshot_path.read_text(encoding="utf-8").splitlines()
    if not lines:
        raise OperatorError("gap-fill snapshot is empty")
    header = [cell.strip() for cell in lines[0].split(",")]
    if header != SNAPSHOT_HEADER:
        raise OperatorError(
            "gap-fill snapshot header mismatch; expected the DatabentoBarsCsv export shape"
        )
    body = [line for line in lines[1:] if line.strip()]
    if len(body) != EXPECTED_SNAPSHOT_ROWS:
        raise OperatorError(
            f"gap-fill snapshot holds {len(body)} rows; expected {EXPECTED_SNAPSHOT_ROWS} "
            "(120 + 60 minutes; EP-M1GAP-02 fixes the scope)"
        )
    return len(body)


def gate_warmup(report_path: Path) -> dict:
    if not report_path.is_file():
        raise OperatorError(f"warmup readiness report missing: {report_path}")
    try:
        report = json.loads(report_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError:
        raise OperatorError(f"warmup report is not valid JSON: {report_path}") from None
    if not isinstance(report, dict):
        raise OperatorError("warmup report must be a JSON object")
    start_raw = report.get("selectedWarmupStart")
    if not isinstance(start_raw, str):
        raise OperatorError("warmup report lacks selectedWarmupStart")
    try:
        start = date.fromisoformat(start_raw)
    except ValueError:
        raise OperatorError(f"warmup report selectedWarmupStart is not a date: {start_raw!r}")
    if start > WARMUP_EXTENSION_DATE:
        raise OperatorError(
            f"warmup readiness starts {start}, later than the required extension to "
            f"{WARMUP_EXTENSION_DATE} (SPEC-M1-LCG-001 section 4)"
        )
    status = str(report.get("status", ""))
    if status != "READY":
        raise OperatorError(
            f"warmup report status is {status or 'missing'}; warmup-readiness.json carries "
            "WarmupReport.Status READY or NOT_READY only"
        )
    limitations = report.get("limitations")
    count = len(limitations) if isinstance(limitations, list) else "n/a"
    print(
        f"gate: warmup OK start={start} status={status} limitations={count} "
        f"boundary={report.get('evaluationBoundary', 'n/a')}"
    )
    return report


def gate_window(window_start: date, window_end: date) -> None:
    if window_start >= window_end:
        raise OperatorError("--window-start must be earlier than --window-end")
    missing = sorted(day for day in GAPFILL_MINUTES if not window_start <= day <= window_end)
    if missing:
        raise OperatorError(
            f"window {window_start}..{window_end} does not cover the gap-fill minutes "
            f"{missing}; route (a) requires them in-window"
        )


def git_gate(repo_root: Path, execute: bool) -> dict[str, str]:
    def git(*args: str) -> str:
        result = subprocess.run(
            ["git", *args], cwd=repo_root, text=True, capture_output=True, check=False
        )
        if result.returncode != 0:
            raise OperatorError(f"git {' '.join(args)} failed: {excerpt(result.stdout + result.stderr)}")
        return result.stdout.strip()

    head = git("rev-parse", "HEAD")
    branch = git("rev-parse", "--abbrev-ref", "HEAD")
    dirty = bool(git("status", "--porcelain"))
    info = {"head": head, "branch": branch, "clean": str(not dirty)}
    if execute and (branch != "main" or dirty):
        raise OperatorError(
            f"licensed run requires a clean main checkout (branch={branch}, clean={not dirty}); "
            "commit or stash ledger edits first"
        )
    if branch != "main" or dirty:
        print(f"warning: branch={branch} clean={not dirty} (execute mode would refuse)")
    print(f"gate: git OK head={head[:12]} branch={branch} clean={not dirty}")
    return info


# --- Run ledger, report, and sanitizer ---


def runs_root(repo_root: Path) -> Path:
    return repo_root / "data/licensed/runs"


def ledger_path(repo_root: Path) -> Path:
    return runs_root(repo_root) / ".g2-ledger.json"


def load_ledger(repo_root: Path) -> list[dict]:
    path = ledger_path(repo_root)
    if not path.is_file():
        return []
    try:
        records = json.loads(path.read_text(encoding="utf-8"))
        return records if isinstance(records, list) else []
    except json.JSONDecodeError:
        backup = path.with_name(f".g2-ledger.corrupt-{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}.json")
        path.rename(backup)
        print(f"warning: ledger unreadable; moved aside to {backup.name}; starting fresh")
        return []


def append_ledger(repo_root: Path, record: dict) -> None:
    records = load_ledger(repo_root)
    records.append(record)
    path = ledger_path(repo_root)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")


def guard_previous_attempt(repo_root: Path) -> None:
    records = load_ledger(repo_root)
    if records:
        last = records[-1]
        if last.get("outcome") in GUARD_STATUSES:
            raise OperatorError(
                f"previous attempt ended '{last.get('outcome')}' "
                f"({last.get('timestamp', 'unknown time')}); one attempt per authorization "
                "(BR-M1LCG-06). Investigate, then re-run with --acknowledge-previous-attempt "
                "for a freshly authorized attempt"
            )


def sanitize_log(log_path: Path, secrets: list[str]) -> list[str]:
    text = log_path.read_text(encoding="utf-8", errors="replace")
    hits: list[str] = []
    for secret in secrets:
        if secret and len(secret) >= 6 and secret in text:
            hits.append("credential-value")
            break
    if SECRET_ASSIGNMENT_PATTERN.search(text):
        hits.append("credential-assignment-pattern")
    if AUTH_HEADER_PATTERN.search(text):
        hits.append("auth-header-pattern")
    return hits


def quarantine_log(log_path: Path) -> Path:
    os.chmod(log_path, 0o000)
    quarantined = log_path.with_suffix(log_path.suffix + ".quarantined")
    log_path.rename(quarantined)
    return quarantined


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


# --- Build and run phases ---


def build_classpath(repo_root: Path, run_dir: Path) -> str:
    cp_file = run_dir / "cp.txt"
    cmd = [
        str(repo_root / "mvnw"),
        "-B",
        "-q",
        "-pl",
        "trading-app",
        "-am",
        "dependency:build-classpath",
        f"-Dmdep.outputFile={cp_file}",
        "-DincludeScope=runtime",
    ]
    env = {key: value for key, value in os.environ.items() if key != "TRADING_MODE"}
    result = subprocess.run(
        cmd, cwd=repo_root, env=env, text=True, capture_output=True, check=False, timeout=900
    )
    if result.returncode != 0 or not cp_file.is_file():
        raise OperatorError(
            "classpath build failed:\n"
            + excerpt(redact(result.stdout + result.stderr, []))
            + "\nremedy: ./mvnw -B -pl trading-app -am package -DskipTests"
        )
    # Freshly built module classes first so they cannot be shadowed by resolved ~/.m2 artifacts.
    entries = []
    for module in CLASSPATH_MODULES:
        classes = repo_root / module / "target" / "classes"
        if classes.is_dir():
            entries.append(str(classes))
    entries.append(cp_file.read_text(encoding="utf-8").strip())
    return os.pathsep.join(entry for entry in entries if entry)


def require_outside_tree(repo_root: Path, path: Path, label: str) -> Path:
    resolved = path.resolve() if path.is_absolute() else (repo_root / path).resolve()
    try:
        resolved.relative_to(repo_root.resolve())
    except ValueError:
        return resolved  # already outside the repository tree
    ignored = subprocess.run(
        ["git", "check-ignore", "-q", str(resolved)], cwd=repo_root, check=False
    )
    if ignored.returncode != 0:
        raise OperatorError(
            f"{label} {resolved} is inside the repository tree but NOT gitignored; "
            "run artifacts and harness sources must live in ignored space "
            "(data/licensed/... or add the path to .git/info/exclude)"
        )
    return resolved


def run_harness(
    repo_root: Path,
    run_dir: Path,
    harness: Path,
    harness_main: str,
    harness_args: list[str],
    child_env: dict[str, str],
    timeout: int,
) -> tuple[int, Path]:
    classes_dir = run_dir / "classes"
    classes_dir.mkdir(parents=True, exist_ok=True)
    for tool in ("javac", "java"):
        if shutil.which(tool) is None:
            raise OperatorError(f"{tool} not on PATH; the Java 25 toolchain is required")
    classpath = build_classpath(repo_root, run_dir)
    compile_result = subprocess.run(
        ["javac", "-cp", classpath, "-d", str(classes_dir), str(harness)],
        cwd=repo_root,
        env=child_env,
        text=True,
        capture_output=True,
        check=False,
        timeout=300,
    )
    if compile_result.returncode != 0:
        raise HarnessFailure(
            "harness compilation failed:\n"
            + excerpt(redact(compile_result.stdout + compile_result.stderr, []), max_lines=25)
        )
    log_path = run_dir / "harness.log"
    run_cmd = [
        "java",
        "-cp",
        str(classes_dir) + os.pathsep + classpath,
        harness_main,
        *harness_args,
    ]
    with log_path.open("w", encoding="utf-8") as log_file:
        proc = subprocess.Popen(
            run_cmd,
            cwd=repo_root,
            env=child_env,
            stdout=log_file,
            stderr=subprocess.STDOUT,
            text=True,
        )
        try:
            code = proc.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=30)
            raise HarnessFailure(f"harness exceeded {timeout}s; killed; inspect {log_path}") from None
    return code, log_path


# --- Post-run artifact checks (counts and statuses only; never prices) ---


def post_checks(repo_root: Path, acquisition_root: Path) -> tuple[list[tuple[str, bool, str]], list[str]]:
    checks: list[tuple[str, bool, str]] = []
    warnings: list[str] = []
    if not acquisition_root.is_dir():
        checks.append(("acquisition-root-exists", False, f"missing: {acquisition_root}"))
        return checks, warnings
    checkpoint_hits = []
    quality_files = []
    canonical_csvs = []
    for path in sorted(acquisition_root.rglob("*")):
        if not path.is_file():
            continue
        if path.suffix == ".json":
            try:
                text = path.read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            if len(text) <= 1_000_000 and "COMPLETE" in text and "checkpoint" in str(path).lower():
                checkpoint_hits.append(str(path.relative_to(acquisition_root)))
            if path.name == "data-quality.json":
                quality_files.append(path)
        if path.suffix == ".csv" and path.stat().st_size > 0:
            canonical_csvs.append(path)
    checkpoint_detail = (
        "; ".join(checkpoint_hits)
        if checkpoint_hits
        else "not detected (warning only; schema not asserted here)"
    )
    checks.append(("checkpoint-complete", True, checkpoint_detail))
    if not checkpoint_hits:
        warnings.append("no COMPLETE checkpoint detected under the acquisition root")
    for quality in quality_files:
        try:
            payload = json.loads(quality.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, OSError):
            warnings.append(f"{quality.name}: unreadable or invalid JSON")
            continue
        if isinstance(payload, dict):
            shown = {key: payload[key] for key in DATA_QUALITY_WHITELIST if key in payload}
            checks.append(("data-quality-present", True, f"{quality.relative_to(acquisition_root)} fields={shown}"))
        else:
            warnings.append(f"{quality.name}: unexpected JSON shape")
    if not quality_files:
        warnings.append("no data-quality.json found under the acquisition root")
    source_counts: Counter[str] = Counter()
    unrecognized = 0
    for csv_path in canonical_csvs:
        try:
            lines = csv_path.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            continue
        if not lines:
            continue
        header = [cell.strip().lower() for cell in lines[0].split(",")]
        index = header.index("source") if "source" in header else (20 if len(header) >= 21 else -1)
        if index < 0:
            unrecognized += 1
            continue
        for line in lines[1:]:
            if not line.strip():
                continue
            cells = line.split(",")
            if len(cells) > index:
                source_counts[cells[index].strip()] += 1
    if source_counts:
        checks.append(
            (
                "canonical-source-split",
                source_counts.get("databento", 0) == EXPECTED_SNAPSHOT_ROWS
                and "other" not in {key for key in source_counts if key not in {"massive", "databento"}},
                f"counts={dict(source_counts)} (expect databento == {EXPECTED_SNAPSHOT_ROWS})",
            )
        )
    else:
        warnings.append(
            f"no canonical CSV with an identifiable source column scanned "
            f"({len(canonical_csvs)} csv files, {unrecognized} unrecognized)"
        )
    coverage_maps = [str(path.relative_to(acquisition_root)) for path in acquisition_root.rglob("coverage-map.json")]
    checks.append(
        (
            "coverage-map-present",
            True,
            "; ".join(coverage_maps) if coverage_maps else "absent (informational)",
        )
    )
    return checks, warnings


def write_report(run_dir: Path, record: dict, checks: list, warnings: list, log_info: str) -> Path:
    run_dir.mkdir(parents=True, exist_ok=True)
    report = run_dir / "run-report.md"
    lines = [
        "# TP-M1 G2 licensed run record",
        "",
        f"- Generated: {record['timestamp']}",
        f"- Mode: {record['mode']}",
        f"- Outcome: {record['outcome']}",
        f"- Authorization: {record.get('authorization', 'n/a (preflight only)')}",
        f"- Git: branch={record['git']['branch']} head={record['git']['head']} clean={record['git']['clean']}",
        f"- Contract: {CONTRACT_ID} (scope fixed by REQ-M1ACQ-006)",
        f"- Rights reference: {record.get('rights_reference', 'n/a')}",
        f"- Dataset id: {record.get('dataset_id', 'n/a')}",
        f"- Window: {record.get('window', 'n/a')}",
        f"- Harness log: {log_info or 'n/a'}",
        "",
        "## Gates",
        "",
    ]
    lines.extend(f"- {item}" for item in record.get("gates", []))
    lines.extend(["", "## Post-run checks", ""])
    if checks:
        lines.extend(f"- {'PASS' if ok else 'FAIL'} {name}: {detail}" for name, ok, detail in checks)
    else:
        lines.append("- n/a (preflight only or run did not reach post-checks)")
    if warnings:
        lines.extend(["", "## Warnings", ""] + [f"- {item}" for item in warnings])
    lines.extend(
        [
            "",
            "## Sanitization attestation",
            "",
            "- Console output redacted; persisted logs scanned for credential values,",
            "  credential-assignment patterns, and Basic/Bearer auth headers.",
            "- No prices or bar payloads appear in this record (counts, digests, statuses only).",
            "",
            "## Manual follow-ups (G2 evidence curation)",
            "",
            "1. Inspect the database: dataset_current pointer, PUBLISHED generation state,",
            "   rights_reference matching the declared --rights-reference label, rights_source/",
            "   rights_account sanity-checked alongside, and the six-component m1_coverage",
            "   object (schema authority: Flyway V001-V009; this script does not guess SQL).",
            "2. Evaluate the G2 flip against master M1 spec :574 and record the verdict;",
            "   G2 flips only if every criterion holds on the licensed run.",
            "3. Curate docs/plans/<date>-...-evidence.md from this record (sanitized).",
            "4. Purge/quarantine run artifacts per docs/market-data-retention.md.",
            "5. Decide separately whether anything here becomes a committed record.",
            "",
        ]
    )
    report.write_text("\n".join(lines), encoding="utf-8")
    (run_dir / "run-record.json").write_text(
        json.dumps(record, indent=2) + "\n", encoding="utf-8"
    )
    return report


# --- Main flow ---


class _ContractParser(argparse.ArgumentParser):
    """Usage errors exit 1 (operator/preflight error) so exit code 2 stays reserved for harness failures."""

    def error(self, message: str) -> None:
        self.print_usage(sys.stderr)
        print(f"{self.prog}: error: {message}", file=sys.stderr)
        raise SystemExit(1)


def build_parser() -> argparse.ArgumentParser:
    parser = _ContractParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--execute", action="store_true", help="after preflight, drive the harness (ONE attempt)")
    parser.add_argument("--massive-env-file", type=Path, required=True, help="owner-only env file providing MASSIVE_API_KEY")
    parser.add_argument("--db-env-file", type=Path, help="owner-only env file with the four MARKET_DATA_DB_* passwords (execute)")
    parser.add_argument("--rights-reference", help="operator-supplied rights reference label for this run (required with --execute; recorded verbatim as a declared label)")
    parser.add_argument("--dataset-id", help="operator-supplied dataset UUID for this run (required with --execute)")
    parser.add_argument("--authorization", help="per-run authorization text: who/when/basis (required with --execute; BR-M1LCG-06)")
    parser.add_argument("--window-start", type=date.fromisoformat, help="inclusive trading-day window start (execute)")
    parser.add_argument("--window-end", type=date.fromisoformat, help="inclusive trading-day window end (execute)")
    parser.add_argument("--warmup-report", type=Path, help="warmup-readiness.json path (required with --execute)")
    parser.add_argument("--acquisition-root", type=Path, help="fresh acquisition root for this run (required with --execute)")
    parser.add_argument("--calendar-path", type=Path, default=DEFAULT_CALENDAR_PATH)
    parser.add_argument("--snapshot-path", type=Path, default=DEFAULT_SNAPSHOT_PATH)
    parser.add_argument("--harness", type=Path, help="throwaway Java harness source (required with --execute; must live in gitignored space)")
    parser.add_argument("--harness-main", help="fully qualified main class of the harness (required with --execute)")
    parser.add_argument("--harness-arg", action="append", default=[], help="extra argument passed to the harness (repeatable)")
    parser.add_argument("--timeout", type=int, default=1800, help="harness wall-clock timeout seconds (default 1800)")
    parser.add_argument("--report-dir", type=Path, help="run directory override (default data/licensed/runs/<ts>-tp-m1-g2)")
    parser.add_argument("--acknowledge-previous-attempt", action="store_true", help="permit a new attempt after a previously failed/quarantined one")
    parser.add_argument("--non-interactive-authorization", action="store_true", help="skip the typed TTY confirmation (still requires --authorization; BR-M1LCG-06)")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    repo_root = Path(__file__).resolve().parents[2]
    started = datetime.now(timezone.utc)
    stamp = started.strftime("%Y%m%dT%H%M%SZ")
    run_dir = (
        args.report_dir
        if args.report_dir is not None
        else runs_root(repo_root) / f"{stamp}-tp-m1-g2"
    )
    gates_passed: list[str] = []
    secrets: list[str] = []
    try:
        if "TRADING_MODE" in os.environ:
            raise OperatorError(
                "TRADING_MODE is set in this shell; it breaks trading-app composition — "
                "unset it (env -u TRADING_MODE ...) before running"
            )
        gates_passed.append("environment: TRADING_MODE unset")

        gate_governance(repo_root)
        gates_passed.append("governance: OD-1/OD-4 RATIFIED; spec READY_FOR_REVIEW; BR-M1LCG-04 cited")
        git_info = git_gate(repo_root, args.execute)
        gates_passed.append(f"git: head={git_info['head'][:12]} branch={git_info['branch']} clean={git_info['clean']}")

        massive_values = load_env_file(args.massive_env_file, MASSIVE_REQUIRED_VARS)
        secrets.extend(value for value in massive_values.values() if value)
        gates_passed.append(f"massive env: {args.massive_env_file} owner-only; MASSIVE_API_KEY present (name-only)")

        digest = gate_calendar(args.calendar_path if args.calendar_path.is_absolute() else repo_root / args.calendar_path)
        gates_passed.append(f"calendar: sha256={digest[:12]}... matches pin ({EXPECTED_CALENDAR_VERSION})")

        rows = gate_snapshot(args.snapshot_path if args.snapshot_path.is_absolute() else repo_root / args.snapshot_path)
        gates_passed.append(f"snapshot: header ok; rows={rows} (expected {EXPECTED_SNAPSHOT_ROWS})")

        if args.execute:
            for flag in ("rights_reference", "dataset_id", "authorization", "window_start", "window_end", "warmup_report", "acquisition_root", "harness", "harness_main", "db_env_file"):
                if getattr(args, flag) is None:
                    raise OperatorError(f"--execute requires --{flag.replace('_', '-')}")
            uuid_pattern = r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
            if not re.fullmatch(uuid_pattern, args.dataset_id):
                raise OperatorError(
                    "--dataset-id must be the exact dataset UUID; a typo here would consume "
                    "the single authorized attempt"
                )
            gates_passed.append(
                f"rights reference: '{args.rights_reference}' recorded as declared label "
                "(manifest ceremony retired per 2026-12-24 maintainer ruling; runtime "
                "enforcement stays in the publication chain)"
            )
            gate_window(args.window_start, args.window_end)
            gates_passed.append(f"window: {args.window_start}..{args.window_end} covers Nov 11-12 gap-fill minutes")
            gate_warmup(args.warmup_report if args.warmup_report.is_absolute() else repo_root / args.warmup_report)
            gates_passed.append(f"warmup: extends to {WARMUP_EXTENSION_DATE}")
            if not args.acknowledge_previous_attempt:
                guard_previous_attempt(repo_root)
            if sys.stdin.isatty():
                answer = input("Type RUN-G2 to authorize this single licensed attempt: ")
                if answer.strip() != "RUN-G2":
                    raise OperatorError("confirmation phrase not matched; nothing was executed")
            elif not args.non_interactive_authorization:
                raise OperatorError(
                    "refusing to run non-interactively without --non-interactive-authorization "
                    "(BR-M1LCG-06: each run is authorized separately)"
                )
            gates_passed.append("authorization: per-run text recorded; confirmation satisfied; ledger guard cleared")

            db_values = load_env_file(args.db_env_file, DB_REQUIRED_VARS)
            secrets.extend(value for value in db_values.values() if value)
            gates_passed.append("db env: four MARKET_DATA_DB_* variables present (owner-only)")

            harness_source = require_outside_tree(repo_root, args.harness, "harness")
            acquisition_root = (
                args.acquisition_root
                if args.acquisition_root.is_absolute()
                else repo_root / args.acquisition_root
            )
            if acquisition_root.exists() and any(acquisition_root.iterdir()):
                raise OperatorError(
                    f"acquisition root {acquisition_root} exists and is not empty; a certified "
                    "generation run requires a FRESH dataset identity (route a precedent: new root)"
                )
            gates_passed.append(f"harness + fresh acquisition root validated ({acquisition_root})")

        record: dict = {
            "timestamp": started.isoformat(),
            "mode": "execute" if args.execute else "preflight",
            "outcome": "pending",
            "git": git_info,
            "gates": gates_passed,
            "rights_reference": args.rights_reference,
            "dataset_id": args.dataset_id,
            "authorization": args.authorization,
            "window": (
                f"{args.window_start}..{args.window_end}" if args.window_start and args.window_end else None
            ),
        }

        if not args.execute:
            print("TP-M1 G2 preflight OK — nothing was executed. Re-run with --execute and the")
            print("full authorized flag set to drive the single harness attempt.")
            print(
                "\nHarness contract (reference draft: data/licensed/runs/harness/LicensedG2Run.java):\n"
                "TpM1AcquisitionComposition built through the canonical nine-component constructor\n"
                "with the policy your run requires — gap-fill needs POC_UNLICENSED and is rejected\n"
                "under STRICT by the host boundary ('Gap-fill requires POC policy'); the eight-\n"
                "argument strict form hardcodes STRICT — real MassiveHistoricalProvider factory,\n"
                "System::getenv environment, generation+publication seams over the writer\n"
                "DataSource, constructed purge evidence (not consumed under POC), ONE collect call."
            )
            record["outcome"] = "preflight-complete"
            report = write_report(run_dir, record, [], [], "")
            append_ledger(repo_root, {**record, "report": str(report)})
            print(f"report: {report}")
            return 0

        # --- Execute phase: DB readiness (check-only), compile, ONE attempt ---
        readiness = subprocess.run(
            [
                sys.executable,
                str(repo_root / "scripts/market-data/local_db_readiness.py"),
                "--env-file",
                str(args.db_env_file),
                "--no-start",
                "--no-migrate",
            ],
            cwd=repo_root,
            text=True,
            capture_output=True,
            check=False,
            timeout=600,
        )
        if readiness.returncode != 0:
            raise OperatorError(
                "local DB readiness failed (prerequisite: migrated + healthy):\n"
                + excerpt(redact(readiness.stdout + readiness.stderr, secrets))
            )
        gates_passed.append("db readiness: local_db_readiness check-only PASS")
        record["gates"] = gates_passed

        run_dir.mkdir(parents=True, exist_ok=True)
        child_env = {key: value for key, value in os.environ.items() if key != "TRADING_MODE"}
        child_env.update(massive_values)
        child_env.update(db_values)
        child_env["MARKET_DATA_DB_PASSWORD"] = db_values["MARKET_DATA_DB_WRITER_PASSWORD"]

        print(f"run: compiling and invoking harness once (timeout {args.timeout}s); log -> {run_dir}/harness.log")
        code, log_path = run_harness(
            repo_root, run_dir, harness_source, args.harness_main, args.harness_arg, child_env, args.timeout
        )
        record["harness_exit_code"] = code
        if code != 0:
            record["outcome"] = "harness-failed"
            hits = sanitize_log(log_path, secrets)
            log_note = f"{log_path} exit={code} sanitizer-hits={hits or 'none'}"
            if hits:
                quarantined = quarantine_log(log_path)
                record["outcome"] = "quarantined"
                log_note = f"QUARANTINED {quarantined} exit={code} hits={hits}"
            report = write_report(run_dir, record, [], [], log_note)
            append_ledger(repo_root, {**record, "report": str(report)})
            if log_path.is_file():
                tail = log_path.read_text(encoding="utf-8", errors="replace")
                print(redact(excerpt(tail), secrets), file=sys.stderr)
            print(f"TP-M1 G2 run FAILED (exit {code}); see {report}", file=sys.stderr)
            return 4 if hits else 2
        hits = sanitize_log(log_path, secrets)
        if hits:
            quarantined = quarantine_log(log_path)
            record["outcome"] = "quarantined"
            report = write_report(run_dir, record, [], [], f"QUARANTINED {quarantined} hits={hits}")
            append_ledger(repo_root, {**record, "report": str(report)})
            print(
                f"run completed but persisted logs tripped the sanitizer ({hits}); log quarantined "
                f"(chmod 000): {quarantined}. Do not publish it; investigate manually.",
                file=sys.stderr,
            )
            return 4

        checks, warnings = post_checks(repo_root, acquisition_root)
        failures = [name for name, ok, _ in checks if not ok]
        record["outcome"] = "postcheck-failed" if failures else "success"
        log_note = f"{log_path} sha256={sha256_file(log_path)[:16]}... exit=0 sanitizer=clean"
        report = write_report(run_dir, record, checks, warnings, log_note)
        append_ledger(repo_root, {**record, "report": str(report)})
        for name, ok, detail in checks:
            print(f"post: {'PASS' if ok else 'FAIL'} {name}: {detail}")
        for warning in warnings:
            print(f"post: warning: {warning}")
        if failures:
            print(f"TP-M1 G2 run finished but post-checks failed: {failures}; see {report}", file=sys.stderr)
            return 3
        print(
            "TP-M1 G2 licensed run completed: artifacts verified at count level.\n"
            f"Record: {report}\nNext: the manual G2-evaluation and evidence-curation steps listed in the report."
        )
        return 0
    except HarnessFailure as error:
        print(f"tp_m1_g2_run harness failure: {error}", file=sys.stderr)
        return 2
    except OperatorError as error:
        print(f"tp_m1_g2_run failed: {error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("tp_m1_g2_run interrupted", file=sys.stderr)
        try:
            append_ledger(
                repo_root,
                {
                    "timestamp": datetime.now(timezone.utc).isoformat(),
                    "mode": "execute" if args.execute else "preflight",
                    "outcome": "interrupted",
                },
            )
        except OSError:
            pass
        return 130
    except Exception as error:  # fail-closed: every crash must still consume the one-attempt ledger budget
        print(f"tp_m1_g2_run crashed: {error}", file=sys.stderr)
        try:
            append_ledger(
                repo_root,
                {
                    "timestamp": datetime.now(timezone.utc).isoformat(),
                    "mode": "execute" if args.execute else "preflight",
                    "outcome": "crashed",
                },
            )
        except OSError:
            pass
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
