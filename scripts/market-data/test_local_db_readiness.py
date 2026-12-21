#!/usr/bin/env python3
"""Focused tests for local_db_readiness operator orchestration."""

from __future__ import annotations

import contextlib
import io
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import local_db_readiness as readiness


def write_env_file(path: Path) -> None:
    path.write_text(
        "\n".join(
            [
                "MARKET_DATA_DB_ADMIN_PASSWORD=admin-secret",
                "MARKET_DATA_DB_MIGRATOR_PASSWORD=migrator-secret",
                "MARKET_DATA_DB_READER_PASSWORD=reader-secret",
                "MARKET_DATA_DB_WRITER_PASSWORD=writer-secret",
            ]
        )
        + "\n",
        encoding="utf-8",
    )
    path.chmod(0o600)


class LocalDbReadinessTest(unittest.TestCase):
    def test_writer_readiness_failure_exits_one_without_success_line(self) -> None:
        def fake_run_sanitized(command, *, cwd, env, secrets, timeout, label):
            role = next(
                argument.split("=", 1)[1]
                for argument in command
                if argument.startswith("--trading.database.role=")
            )
            if role == "market_data_writer":
                return subprocess.CompletedProcess(
                    command,
                    1,
                    stdout="",
                    stderr="DatabaseNotReady profile=timescaledb category=DB_WRITE_DENIED\n",
                )
            return subprocess.CompletedProcess(
                command,
                0,
                stdout="DatabaseReady profile=timescaledb\n",
                stderr="",
            )

        with tempfile.TemporaryDirectory() as temporary:
            env_file = Path(temporary) / "db.env"
            write_env_file(env_file)
            stdout = io.StringIO()
            stderr = io.StringIO()
            with (
                mock.patch.object(readiness, "ensure_service"),
                mock.patch.object(
                    readiness, "packaged_app_jar", return_value=Path("synthetic.jar")
                ),
                mock.patch.object(
                    readiness, "run_sanitized", side_effect=fake_run_sanitized
                ),
                contextlib.redirect_stdout(stdout),
                contextlib.redirect_stderr(stderr),
            ):
                exit_code = readiness.main(
                    ["--env-file", str(env_file), "--no-start", "--no-migrate"]
                )

        self.assertEqual(1, exit_code)
        self.assertIn(
            "readiness: role=market_data_reader status=pass", stdout.getvalue()
        )
        self.assertIn(
            "readiness failed for market_data_writer", stderr.getvalue()
        )
        self.assertIn("DB_WRITE_DENIED", stderr.getvalue())
        self.assertNotIn(
            "TP-M1 local database readiness OK",
            stdout.getvalue() + stderr.getvalue(),
        )


if __name__ == "__main__":
    unittest.main()
