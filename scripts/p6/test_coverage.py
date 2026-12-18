#!/usr/bin/env python3
"""Focused tests for P6 coverage-gate parsing and disposition logic."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import coverage


def write_xml(path: Path, class_stats: dict[str, tuple[int, int]]) -> None:
    classes = "\n".join(
        f'<class name="{name}"><counter type="BRANCH" missed="{missed}" covered="{covered}"/></class>'
        for name, (covered, missed) in class_stats.items()
    )
    path.write_text(f"<report>{classes}</report>", encoding="utf-8")


def passing_stats() -> dict[str, tuple[int, int]]:
    return {
        "com/melg/trading/backtesting/ExecutionSimulator": (85, 15),
        "com/melg/trading/backtesting/RiskManager": (34, 1),
        "com/melg/trading/backtesting/TradingLedger": (85, 15),
        "com/melg/trading/backtesting/BacktestRun": (85, 15),
    }


class CoverageGateTest(unittest.TestCase):
    def test_all_classes_at_threshold_pass(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            xml = Path(temporary) / "jacoco.xml"
            write_xml(xml, passing_stats())
            result = coverage.extract(xml, None)
            self.assertFalse(result["blocksGo"])
            self.assertEqual(85.0, result["targetPercent"])
            self.assertTrue(all(row["disposition"] == "PASS" for row in result["classes"]))
            self.assertEqual(
                0,
                coverage.main(
                    ["--xml", str(xml), "--output", str(Path(temporary) / "out.json")]
                ),
            )

    def test_below_threshold_requires_exception_and_valid_exception_is_bound(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            xml = Path(temporary) / "jacoco.xml"
            stats = passing_stats()
            stats["com/melg/trading/backtesting/ExecutionSimulator"] = (84, 16)
            write_xml(xml, stats)
            blocked = coverage.extract(xml, None)
            simulator = next(
                row
                for row in blocked["classes"]
                if row["class"].endswith("ExecutionSimulator")
            )
            self.assertEqual("EXCEPTION_REQUIRED", simulator["disposition"])
            self.assertTrue(blocked["blocksGo"])
            revision = "a" * 40
            exceptions = Path(temporary) / "exceptions.json"
            exceptions.write_text(
                json.dumps(
                    {
                        "schemaVersion": coverage.EXCEPTIONS_SCHEMA_VERSION,
                        "revision": revision,
                        "approvedBy": "Maintainer",
                        "exceptions": {
                            "com/melg/trading/backtesting/ExecutionSimulator": {
                                "reference": "waiver-1",
                                "untestedBehaviors": ["short-side gap branch"],
                            }
                        },
                    }
                ),
                encoding="utf-8",
            )
            approved = coverage.extract(xml, exceptions, revision)
            self.assertFalse(approved["blocksGo"])
            self.assertIn("exceptions", approved)
            simulator = next(
                row
                for row in approved["classes"]
                if row["class"].endswith("ExecutionSimulator")
            )
            self.assertEqual("APPROVED_EXCEPTION", simulator["disposition"])
            with self.assertRaises(coverage.CoverageError):
                coverage.extract(xml, exceptions, "b" * 40)

    def test_missing_counter_zero_branch_duplicate_and_unknown_exception_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            dir_path = Path(temporary)
            stats = passing_stats()
            del stats["com/melg/trading/backtesting/RiskManager"]
            stats["com/melg/trading/backtesting/BacktestRun"] = (0, 0)
            write_xml(dir_path / "missing.xml", stats)
            result = coverage.extract(dir_path / "missing.xml", None)
            rows = {row["class"]: row for row in result["classes"]}
            self.assertEqual("MISSING_CLASS", rows["com/melg/trading/backtesting/RiskManager"]["measurement"])
            self.assertEqual(
                "ZERO_BRANCH_COUNTER",
                rows["com/melg/trading/backtesting/BacktestRun"]["measurement"],
            )
            self.assertTrue(result["blocksGo"])

            duplicate = dir_path / "duplicate.xml"
            duplicate.write_text(
                '<report><class name="com/melg/trading/backtesting/RiskManager">'
                '<counter type="BRANCH" missed="1" covered="1"/></class>'
                '<class name="com/melg/trading/backtesting/RiskManager">'
                '<counter type="BRANCH" missed="1" covered="1"/></class></report>',
                encoding="utf-8",
            )
            with self.assertRaises(coverage.CoverageError):
                coverage.extract(duplicate, None)

            exceptions = dir_path / "bad-exceptions.json"
            exceptions.write_text(
                json.dumps(
                    {
                        "schemaVersion": coverage.EXCEPTIONS_SCHEMA_VERSION,
                        "revision": "a" * 40,
                        "approvedBy": "Maintainer",
                        "exceptions": {"unknown/Class": {"reference": "x", "untestedBehaviors": ["x"]}},
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaises(coverage.CoverageError):
                coverage.extract(dir_path / "missing.xml", exceptions, "a" * 40)


if __name__ == "__main__":
    unittest.main()
