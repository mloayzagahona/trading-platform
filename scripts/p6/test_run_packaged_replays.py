#!/usr/bin/env python3
"""Focused checks for the packaged replay runner's fail-closed behavior."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_packaged_replays as runner


class PackagedReplayRunnerTest(unittest.TestCase):
    def test_comparison_detects_altered_copied_output(self) -> None:
        with tempfile.TemporaryDirectory(dir="/tmp/opencode") as temporary:
            first = Path(temporary) / "first"
            second = Path(temporary) / "second"
            for directory in (first, second):
                directory.mkdir()
                for name in runner.NINE_ARTIFACTS:
                    if name.endswith(".csv"):
                        (directory / name).write_text("schema_version\n1\n", encoding="utf-8")
                    elif name == "events.jsonl":
                        (directory / name).write_text("", encoding="utf-8")
                    else:
                        (directory / name).write_text("{}\n", encoding="utf-8")
            runner.compare_artifact_directories(first, second)
            modified = second / "signals.csv"
            modified.write_text("schema_version\n2\n", encoding="utf-8")
            with self.assertRaises(runner.PackagedReplayError) as context:
                runner.compare_artifact_directories(first, second)
            self.assertIn("signals.csv", str(context.exception))

    def test_missing_copied_artifact_is_not_normalized_away(self) -> None:
        with tempfile.TemporaryDirectory(dir="/tmp/opencode") as temporary:
            first = Path(temporary) / "first"
            second = Path(temporary) / "second"
            for directory in (first, second):
                directory.mkdir()
                for name in runner.NINE_ARTIFACTS:
                    if name.endswith(".csv"):
                        (directory / name).write_text("schema_version\n1\n", encoding="utf-8")
                    elif name == "events.jsonl":
                        (directory / name).write_text("", encoding="utf-8")
                    else:
                        (directory / name).write_text("{}\n", encoding="utf-8")
            (second / "fills.csv").unlink()
            with self.assertRaises(runner.PackagedReplayError) as context:
                runner.compare_artifact_directories(first, second)
            self.assertIn("fills.csv", str(context.exception))

    def test_unavailable_network_isolation_refuses_online_execution(self) -> None:
        with self.assertRaises(runner.IsolationError) as context:
            runner.validate_isolation("/bin/false")
        self.assertIn("refusing online replay", str(context.exception))


if __name__ == "__main__":
    unittest.main()
