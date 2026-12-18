#!/usr/bin/env python3
"""Extract per-class branch coverage dispositions from full-suite JaCoCo XML."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

CRITICAL_CLASSES = [
    "com/melg/trading/backtesting/ExecutionSimulator",
    "com/melg/trading/backtesting/RiskManager",
    "com/melg/trading/backtesting/TradingLedger",
    "com/melg/trading/backtesting/BacktestRun",
]
EXCEPTIONS_SCHEMA_VERSION = "p6-coverage-exceptions-v1"


class CoverageError(RuntimeError):
    """Raised when the XML or exception evidence cannot produce an auditable report."""


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _load_exceptions(path: Path, revision: str | None) -> tuple[dict[str, dict], dict]:
    if not path.is_file():
        raise CoverageError(f"exceptions file missing: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise CoverageError("exceptions file must be a JSON object")
    if raw.get("schemaVersion") != EXCEPTIONS_SCHEMA_VERSION:
        raise CoverageError("unsupported exceptions schemaVersion")
    exception_revision = raw.get("revision")
    approved_by = raw.get("approvedBy")
    entries = raw.get("exceptions")
    if not isinstance(exception_revision, str) or not re.fullmatch(
        r"[0-9a-f]{40}", exception_revision
    ):
        raise CoverageError("exceptions revision must be a 40-character git SHA")
    if revision is not None and exception_revision != revision:
        raise CoverageError("exceptions revision does not match --revision")
    if not isinstance(approved_by, str) or not approved_by.strip():
        raise CoverageError("exceptions approvedBy must not be blank")
    if not isinstance(entries, dict):
        raise CoverageError("exceptions must be an object keyed by class")
    unknown = sorted(set(entries) - set(CRITICAL_CLASSES))
    if unknown:
        raise CoverageError(f"exceptions contain unknown classes: {unknown}")
    validated: dict[str, dict] = {}
    for class_name, entry in entries.items():
        if not isinstance(entry, dict) or set(entry) - {"reference", "untestedBehaviors"}:
            raise CoverageError(f"invalid exception entry for {class_name}")
        reference = entry.get("reference")
        behaviors = entry.get("untestedBehaviors")
        if not isinstance(reference, str) or not reference.strip():
            raise CoverageError(f"exception for {class_name} requires a nonblank reference")
        if not isinstance(behaviors, list) or not behaviors or not all(
            isinstance(item, str) and item.strip() for item in behaviors
        ):
            raise CoverageError(f"exception for {class_name} requires untestedBehaviors")
        validated[class_name] = {
            "reference": reference.strip(),
            "untestedBehaviors": [item.strip() for item in behaviors],
        }
    metadata = {
        "path": str(path.resolve()),
        "sha256": _sha256_file(path),
        "revision": exception_revision,
        "approvedBy": approved_by.strip(),
    }
    return validated, metadata


def extract(
    xml_path: Path, exceptions_path: Path | None, revision: str | None = None
) -> dict:
    if not xml_path.is_file():
        raise CoverageError(f"JaCoCo XML missing: {xml_path}")
    root = ET.parse(xml_path).getroot()
    classes: dict[str, ET.Element] = {}
    for element in root.findall(".//class"):
        name = element.attrib.get("name")
        if not name:
            continue
        if name in classes:
            raise CoverageError(f"duplicate class definition in XML: {name}")
        classes[name] = element
    exceptions: dict[str, dict] = {}
    exceptions_metadata: dict | None = None
    if exceptions_path is not None:
        if revision is None:
            raise CoverageError("--revision is required when --exceptions is provided")
        exceptions, exceptions_metadata = _load_exceptions(exceptions_path, revision)
    rows = []
    blocks_go = False
    for class_name in CRITICAL_CLASSES:
        element = classes.get(class_name)
        if element is None:
            rows.append(
                {
                    "class": class_name,
                    "measurement": "MISSING_CLASS",
                    "blocksGo": True,
                }
            )
            blocks_go = True
            continue
        branch = element.find("./counter[@type='BRANCH']")
        if branch is None:
            rows.append(
                {
                    "class": class_name,
                    "measurement": "MISSING_BRANCH_COUNTER",
                    "blocksGo": True,
                }
            )
            blocks_go = True
            continue
        covered = int(branch.attrib.get("covered", "0"))
        missed = int(branch.attrib.get("missed", "0"))
        total = covered + missed
        if total == 0:
            rows.append(
                {
                    "class": class_name,
                    "measurement": "ZERO_BRANCH_COUNTER",
                    "covered": 0,
                    "missed": 0,
                    "total": 0,
                    "blocksGo": True,
                }
            )
            blocks_go = True
            continue
        ratio = covered / total
        target_met = ratio >= 0.85
        entry = {
            "covered": covered,
            "missed": missed,
            "total": total,
            "ratio": ratio,
            "percent": f"{ratio * 100:.2f}%",
        }
        if target_met:
            entry["disposition"] = "PASS"
            entry["blocksGo"] = False
        else:
            exception = exceptions.get(class_name)
            if exception is not None:
                entry["disposition"] = "APPROVED_EXCEPTION"
                entry["exceptionReference"] = exception["reference"]
                entry["untestedBehaviors"] = exception["untestedBehaviors"]
                entry["blocksGo"] = False
            else:
                entry["disposition"] = "EXCEPTION_REQUIRED"
                entry["blocksGo"] = True
                blocks_go = True
        rows.append({"class": class_name, **entry})
    document = {
        "schemaVersion": "p6-coverage-v1",
        "xmlPath": str(xml_path),
        "targetPercent": 85.0,
        "classes": rows,
        "blocksGo": blocks_go,
    }
    if exceptions_metadata is not None:
        document["exceptions"] = exceptions_metadata
    return document


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--xml", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--exceptions", type=Path)
    parser.add_argument("--revision")
    args = parser.parse_args(argv)
    try:
        document = extract(
            args.xml.resolve(),
            args.exceptions.resolve() if args.exceptions else None,
            args.revision,
        )
    except (CoverageError, ET.ParseError, json.JSONDecodeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2
    args.output.resolve().parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(document, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    for row in document["classes"]:
        if "percent" in row:
            print(
                f"{row['class'].rsplit('/', 1)[-1]}: {row['covered']}/{row['total']} "
                f"({row['percent']}) {row['disposition']}"
            )
        else:
            print(f"{row['class'].rsplit('/', 1)[-1]}: {row['measurement']} blocksGo=True")
    print(f"Coverage report: {args.output} blocksGo={document['blocksGo']}")
    return 1 if document["blocksGo"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
