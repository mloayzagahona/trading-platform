#!/usr/bin/env python3
"""Focused checks for the packaged replay runner's fail-closed behavior."""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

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

    def test_replay_environment_pins_and_scrubs_ambient_overrides(self) -> None:
        ambient = {
            "PATH": "/usr/bin:/bin",
            "HOME": "/tmp/home",
            "TRADING_MODE": "paper",
            "TRADING_MARKET_DATA_TIMEFRAMES": "1m",
            "SPRING_PROFILES_ACTIVE": "json-logs",
            "JAVA_TOOL_OPTIONS": "-Dambient=true",
            "_JAVA_OPTIONS": "-Dambient=true",
            "JDK_JAVA_OPTIONS": "-Dambient=true",
            "TZ": "Pacific/Honolulu",
            "LANG": "fr_FR.UTF-8",
        }
        with mock.patch.dict(os.environ, ambient, clear=True):
            env = runner.replay_environment()
            self.assertEqual("UTC", env["TZ"])
            self.assertEqual("C.UTF-8", env["LANG"])
            self.assertEqual("C.UTF-8", env["LC_ALL"])
            self.assertEqual("/usr/bin:/bin", env["PATH"])
            self.assertEqual("/tmp/home", env["HOME"])
            for removed in (
                "TRADING_MODE",
                "TRADING_MARKET_DATA_TIMEFRAMES",
                "SPRING_PROFILES_ACTIVE",
                "JAVA_TOOL_OPTIONS",
                "_JAVA_OPTIONS",
                "JDK_JAVA_OPTIONS",
            ):
                self.assertNotIn(removed, env)
            provenance = runner.environment_provenance()
            self.assertEqual("pinned-minimal-child-environment", provenance["mode"])
            self.assertEqual(runner.PINNED_ENV, provenance["pinnedVariables"])
            self.assertEqual(
                {
                    "_JAVA_OPTIONS",
                    "JAVA_TOOL_OPTIONS",
                    "JDK_JAVA_OPTIONS",
                    "LANG",
                    "SPRING_PROFILES_ACTIVE",
                    "TRADING_MARKET_DATA_TIMEFRAMES",
                    "TRADING_MODE",
                    "TZ",
                },
                set(provenance["strippedAmbientVariables"]),
            )


if __name__ == "__main__":
    unittest.main()
