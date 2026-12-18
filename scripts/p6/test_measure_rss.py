#!/usr/bin/env python3
"""Focused tests for P6 RSS measurement parsing."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import measure_rss
import run_packaged_replays as runner


class MeasureRssTest(unittest.TestCase):
    def test_parses_peak_rss_and_elapsed(self) -> None:
        parsed = measure_rss.parse_time_log(
            "Maximum resident set size (kbytes): 123456\n"
            "Elapsed (wall clock) time (h:mm:ss or m:ss): 0:01.23\n"
        )
        self.assertEqual(123456, parsed["peakRssKb"])
        self.assertEqual(120.56, parsed["peakRssMiB"])
        self.assertEqual("0:01.23", parsed["elapsedText"])

    def test_missing_rss_fails(self) -> None:
        with self.assertRaises(runner.PackagedReplayError):
            measure_rss.parse_time_log("Elapsed (wall clock) time (h:mm:ss or m:ss): 0:00.01\n")

    def test_empty_fixture_and_missing_rows_fail(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            bars = Path(temporary) / "bars.csv"
            for text in ("", "timestamp,open,high,low,close,volume\n"):
                bars.write_text(text, encoding="utf-8")
                with self.assertRaises(runner.PackagedReplayError):
                    measure_rss.count_fixture_rows(bars)
            bars.write_text(
                "timestamp,open,high,low,close,volume\n"
                "2026-01-15T14:31:00Z,1,1,1,1,1\n",
                encoding="utf-8",
            )
            self.assertEqual(1, measure_rss.count_fixture_rows(bars))


if __name__ == "__main__":
    unittest.main()
