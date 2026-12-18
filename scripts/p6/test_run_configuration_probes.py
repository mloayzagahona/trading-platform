#!/usr/bin/env python3
"""Focused tests for P6 strict-configuration probe classification."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_configuration_probes as probes


class ConfigurationProbesTest(unittest.TestCase):
    def test_diagnostic_requires_error_context_and_full_log(self) -> None:
        self.assertTrue(
            probes.error_context_matches(
                "Failed to bind properties: unknown field timeframess", "timeframess"
            )
        )
        self.assertFalse(
            probes.error_context_matches(
                "starting with --trading.market-data.timeframess", "timeframess"
            )
        )
        self.assertFalse(probes.error_context_matches("timeframess", "timeframess"))

    def test_probe_classification_requires_strict_negative_evidence(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            definition = {"unknownField": "unknown-field"}
            stdout_log = root / "stdout.log"
            stderr_log = root / "stderr.log"
            stdout_log.write_text("", encoding="utf-8")
            stderr_log.write_text(
                "property=trading.backtesting.unknown-field reason=unknown property", encoding="utf-8"
            )
            valid = {
                "exitCode": 0,
                "stdoutHasReplayCompleted": True,
                "completedRunDirectories": 1,
                "manifestStatus": "COMPLETED",
            }
            negative = {
                "exitCode": 1,
                "stdoutHasSnapshot": False,
                "stdoutHasReplayCompleted": False,
                "resultEntries": [],
                "completedRunDirectories": 0,
                "stdoutLog": str(stdout_log),
                "stderrLog": str(stderr_log),
            }
            passing = probes.classify_probe(definition, valid, negative)
            self.assertTrue(passing["passed"])
            self.assertTrue(passing["diagnosticMatchesField"])
            self.assertTrue(passing["noReplayStart"])

            accepted = dict(negative)
            accepted["exitCode"] = 0
            accepted["completedRunDirectories"] = 1
            failed = probes.classify_probe(definition, valid, accepted)
            self.assertFalse(failed["passed"])
            self.assertFalse(failed["negativePassed"])


if __name__ == "__main__":
    unittest.main()
