#!/usr/bin/env python3
"""Focused checks for the packaged replay runner's fail-closed behavior."""

from __future__ import annotations

import copy
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_packaged_replays as runner


class PackagedReplayRunnerTest(unittest.TestCase):
    def test_comparison_detects_altered_copied_output(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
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
        with tempfile.TemporaryDirectory() as temporary:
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
            "JAVA_HOME": "/opt/java",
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
            self.assertEqual("/opt/java", env["JAVA_HOME"])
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

    def test_digest_file_and_isolation_success_checks(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            (directory / "bars.csv").write_bytes(b"bars")
            digest = hashlib.sha256(b"bars").hexdigest()
            (directory / "digests.sha256").write_text(
                f"{digest}  bars.csv\n", encoding="utf-8"
            )
            self.assertEqual({"bars.csv": digest}, runner.verify_digest_file(directory))
            (directory / "digests.sha256").write_text("malformed\n", encoding="utf-8")
            with self.assertRaises(runner.PackagedReplayError) as malformed:
                runner.verify_digest_file(directory)
            self.assertIn("malformed fixture digest line", str(malformed.exception))
            (directory / "digests.sha256").write_text(
                f"{digest}  bars.csv\n", encoding="utf-8"
            )
            (directory / "bars.csv").write_bytes(b"changed")
            with self.assertRaises(runner.PackagedReplayError):
                runner.verify_digest_file(directory)

        prefix = runner.validate_isolation("/bin/true")
        self.assertEqual(
            ["/bin/true", "--user", "--map-current-user", "--net", "--"], prefix
        )

    def test_run_command_wraps_timeout_and_execution_errors(self) -> None:
        with mock.patch.object(
            subprocess, "run", side_effect=subprocess.TimeoutExpired(["missing"], 1)
        ):
            with self.assertRaises(runner.PackagedReplayError) as timeout:
                runner.run_command(["missing"], Path("."), timeout=1)
            self.assertIn("command failed to execute", str(timeout.exception))
            self.assertIn("missing", str(timeout.exception))
        with mock.patch.object(subprocess, "run", side_effect=OSError("not found")):
            with self.assertRaises(runner.PackagedReplayError) as missing:
                runner.run_command(["missing"], Path("."))
            self.assertIn("missing", str(missing.exception))

    def test_descriptor_inventory_and_known_answer_validation(self) -> None:
        descriptor = {
            "analysisProviders": [
                {
                    "providerId": "jadecap-detectors",
                    "providerVersion": "1",
                    "apiVersion": "1",
                    "providedCapabilities": [],
                    "requiredCapabilities": [],
                },
                {
                    "providerId": "ttfm-detectors",
                    "providerVersion": "1",
                    "apiVersion": "1",
                    "providedCapabilities": [],
                    "requiredCapabilities": [],
                },
            ],
            "strategyProfiles": [
                {
                    "profileId": "JADECAP_POC_H1_M5",
                    "providerVersion": "0.1",
                    "apiVersion": "2",
                    "priority": 60,
                    "requiredCapabilities": [],
                },
                {
                    "profileId": "TTFM_2027_POC_FIXED_H4_M15",
                    "providerVersion": "0.7",
                    "apiVersion": "2",
                    "priority": 50,
                    "requiredCapabilities": [],
                },
            ],
        }
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "inventory.json"
            path.write_text(json.dumps(descriptor), encoding="utf-8")
            self.assertEqual(descriptor, runner.validate_descriptor_inventory(path))
            invalid = copy.deepcopy(descriptor)
            invalid["strategyProfiles"][0].pop("priority")
            path.write_text(json.dumps(invalid), encoding="utf-8")
            with self.assertRaises(runner.PackagedReplayError):
                runner.validate_descriptor_inventory(path)

        with self.assertRaises(runner.PackagedReplayError):
            runner.assert_known_answer("unknown-case", Path("."), {}, {})
        with self.assertRaises(runner.PackagedReplayError):
            runner.assert_known_answer(
                "ttfm-only", Path("."), {}, {"canonicalHash": "wrong"}
            )

    def test_git_provenance_checks_return_codes_and_dirty_tree(self) -> None:
        clean = [
            subprocess.CompletedProcess(["git"], 0, "abc123\n", ""),
            subprocess.CompletedProcess(["git"], 0, "", ""),
        ]
        with mock.patch.object(runner, "run_command", side_effect=clean):
            revision, dirty, lines = runner.git_provenance(Path("."))
        self.assertEqual("abc123", revision)
        self.assertFalse(dirty)
        self.assertEqual([], lines)

        failed = [
            subprocess.CompletedProcess(["git"], 1, "", "bad revision"),
        ]
        with mock.patch.object(runner, "run_command", side_effect=failed):
            with self.assertRaises(runner.PackagedReplayError):
                runner.git_provenance(Path("."))

        dirty_results = [
            subprocess.CompletedProcess(["git"], 0, "abc123\n", ""),
            subprocess.CompletedProcess(["git"], 0, "?? stray.txt\n", ""),
        ]
        with mock.patch.object(runner, "run_command", side_effect=dirty_results):
            with self.assertRaises(runner.PackagedReplayError):
                runner.git_provenance(Path("."))

    def test_output_directory_rejects_unsafe_roots_and_requires_force(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            repo = root / "repo"
            repo.mkdir()
            output = root / "out"
            self.assertEqual(output.resolve(), runner.prepare_output_directory(output, repo))
            (output / "stale.txt").write_text("stale", encoding="utf-8")
            with self.assertRaises(runner.PackagedReplayError):
                runner.prepare_output_directory(output, repo)
            runner.prepare_output_directory(output, repo, force=True)
            self.assertFalse((output / "stale.txt").exists())
            with self.assertRaises(runner.PackagedReplayError):
                runner.prepare_output_directory(repo, repo)

    def test_provenance_validator_mutations_are_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            document = self._valid_evidence(Path(temporary))
            runner.validate_provenance_document(document)

            dirty = copy.deepcopy(document)
            dirty["workingTreeClean"] = False
            with self.assertRaises(runner.PackagedReplayError):
                runner.validate_provenance_document(dirty)

            invalid_pair = copy.deepcopy(document)
            invalid_pair["cases"]["ttfm-only"]["pairComparison"][
                "allNineArtifactsEqual"
            ] = False
            with self.assertRaises(runner.PackagedReplayError):
                runner.validate_provenance_document(invalid_pair)

            invalid_digest = copy.deepcopy(document)
            invalid_digest["cases"]["ttfm-only"]["runs"]["a"]["inputDigests"][
                "bars.csv"
            ] = "mismatch"
            with self.assertRaises(runner.PackagedReplayError):
                runner.validate_provenance_document(invalid_digest)

            mutated_jar = Path(document["executable"]["path"])
            mutated_jar.write_bytes(b"changed")
            with self.assertRaises(runner.PackagedReplayError):
                runner.validate_provenance_document(document)

    def _valid_evidence(self, directory: Path) -> dict:
        jar = directory / "app.jar"
        jar.write_bytes(b"jar")
        jar_sha = runner.sha256_file(jar)
        descriptor_sha = "d" * 64
        digest_map = {
            "bars.csv": "bars",
            "instruments.yaml": "instruments",
            "calendar.yaml": "calendar",
        }
        manifest = {
            "configurationSha256": "a" * 64,
            "semanticConfiguration": "config",
            "capabilityBindings": {"ttfm.bias.v1": "ttfm-detectors"},
            "enabledProfileIds": ["TTFM_2027_POC_FIXED_H4_M15"],
            "strategyApiVersions": ["2"],
            "providerApiVersions": ["1"],
            "conflictPolicy": "REJECT_OPPOSING",
            "ambiguousExitPolicy": "STOP_FIRST",
            "limitFillPolicy": "STRICT_TRADE_THROUGH",
            "endOfDataPolicy": "MARK_OPEN_AND_FLAG",
        }
        run = {
            "invocation": {"arguments": ["--trading.mode=BACKTEST"]},
            "inputDigests": dict(digest_map),
            "fixtureId": "MNQ-P4-SYNTHETIC-v1",
            "fixtureSource": "data/synthetic/p4-replay",
            "manifest": manifest,
            "result": {},
            "artifacts": {name: "hash" for name in runner.NINE_ARTIFACTS},
            "allocatedRunDirectory": "run-0001",
        }
        run_b = copy.deepcopy(run)
        run_b["allocatedRunDirectory"] = "run-0002"
        case = {
            "fixtureFiles": dict(digest_map),
            "runs": {"a": run, "b": run_b},
            "pairComparison": {
                "allNineArtifactsEqual": True,
                "logicalRecordsEqual": True,
                "canonicalHashEqual": True,
                "configurationSha256Equal": True,
                "allocatedRunNumbers": ["run-0001", "run-0002"],
            },
        }
        return {
            "sourceRevision": "a" * 40,
            "workingTreeClean": True,
            "developmentTrial": False,
            "executable": {
                "path": str(jar),
                "jarSha256": jar_sha,
                "java": "java",
                "javaVersion": "25",
                "mavenVersion": "3.9.11",
            },
            "preparation": {
                "jarSha256": jar_sha,
                "descriptorInventorySha256": descriptor_sha,
            },
            "descriptorInventorySha256": descriptor_sha,
            "descriptorInventory": {
                "analysisProviders": [{"providerId": "jadecap-detectors"}],
                "strategyProfiles": [{"profileId": "JADECAP_POC_H1_M5"}],
            },
            "isolation": {
                "mode": "unshare-network-namespace",
                "commandPrefix": ["unshare", "--net"],
                "verified": True,
            },
            "environment": runner.environment_provenance(),
            "expectedArtifacts": list(runner.NINE_ARTIFACTS),
            "cases": {
                "ttfm-only": case,
                "combined-same-direction": copy.deepcopy(case),
                "jadecap-bullish": copy.deepcopy(case),
            },
            "allSixRunsRequired": True,
        }


if __name__ == "__main__":
    unittest.main()
