#!/usr/bin/env python3
"""Extract per-class branch coverage dispositions from full-suite JaCoCo XML."""

from __future__ import annotations

import argparse
import json
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

CRITICAL_CLASSES = [
    "com/melg/trading/backtesting/ExecutionSimulator",
    "com/melg/trading/backtesting/RiskManager",
    "com/melg/trading/backtesting/TradingLedger",
    "com/melg/trading/backtesting/BacktestRun",
]


class CoverageError(RuntimeError):
    """Raised when the XML or exception evidence cannot produce an auditable report."""


def extract(xml_path: Path, exceptions_path: Path | None) -> dict:
    if not xml_path.is_file():
        raise CoverageError(f"JaCoCo XML missing: {xml_path}")
    root = ET.parse(xml_path).getroot()
    classes = {
        element.attrib.get("name"): element
        for element in root.findall(".//class")
        if element.attrib.get("name")
    }
    exceptions: dict[str, dict] = {}
    if exceptions_path is not None:
        if not exceptions_path.is_file():
            raise CoverageError(f"exceptions file missing: {exceptions_path}")
        raw = json.loads(exceptions_path.read_text(encoding="utf-8"))
        if not isinstance(raw, dict):
            raise CoverageError("exceptions file must be a JSON object")
        exceptions = raw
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
        ratio = covered / total if total else None
        target_met = ratio is not None and ratio >= 0.90
        entry = {"covered": covered, "missed": missed, "total": total, "ratio": ratio}
        if ratio is not None:
            entry["percent"] = f"{ratio * 100:.2f}%"
        if target_met:
            entry["disposition"] = "PASS"
            entry["blocksGo"] = False
        else:
            exception = exceptions.get(class_name)
            valid_exception = (
                isinstance(exception, dict)
                and isinstance(exception.get("reference"), str)
                and exception["reference"].strip()
                and isinstance(exception.get("untestedBehaviors"), list)
                and len(exception["untestedBehaviors"]) > 0
                and all(isinstance(item, str) and item.strip() for item in exception["untestedBehaviors"])
            )
            if valid_exception:
                entry["disposition"] = "APPROVED_EXCEPTION"
                entry["exceptionReference"] = exception["reference"].strip()
                entry["untestedBehaviors"] = exception["untestedBehaviors"]
                entry["blocksGo"] = False
            else:
                entry["disposition"] = "EXCEPTION_REQUIRED"
                entry["blocksGo"] = True
                blocks_go = True
        rows.append({"class": class_name, **entry})
    return {
        "schemaVersion": "p6-coverage-v1",
        "xmlPath": str(xml_path),
        "targetPercent": 90.0,
        "classes": rows,
        "blocksGo": blocks_go,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--xml", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--exceptions", type=Path)
    args = parser.parse_args(argv)
    try:
        document = extract(args.xml.resolve(), args.exceptions.resolve() if args.exceptions else None)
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
