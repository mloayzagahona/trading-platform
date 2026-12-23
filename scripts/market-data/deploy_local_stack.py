#!/usr/bin/env python3
"""Build and run the local POC stack: pinned TimescaleDB plus the one-shot app readiness job.

Strategy A: package the app jar on the host first, then build the Docker image
from it. Database data persists as host files under MARKET_DATA_DB_DATA_DIR
(default ./data/timescaledb). The app container shares the database container's
network namespace because the timescaledb profile only accepts loopback hosts.
Migrations are applied from the host through the packaged Flyway jars, the same
path local_db_readiness.py uses. Secret values are never printed.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import local_db_readiness as readiness

APP_JOB_MARKER = "DatabaseReady profile=timescaledb"
APP_ROLE = "market_data_writer"


class DeployError(readiness.OperatorError):
    """Raised when the containerized stack cannot reach a ready state."""


def compose_command(repo_root: Path) -> list[str]:
    return [
        "docker",
        "compose",
        "-f",
        str(repo_root / "compose.timescaledb.yaml"),
        "-f",
        str(repo_root / "compose.app.yaml"),
    ]


def compose_env(values: dict[str, str], port: str) -> dict[str, str]:
    env = os.environ.copy()
    for name in readiness.REQUIRED_VARIABLES:
        env[name] = values[name]
    env["MARKET_DATA_DB_PORT"] = port
    return env


def package_jar(repo_root: Path, secrets: list[str]) -> None:
    result = readiness.run_sanitized(
        [
            str(repo_root / "mvnw"),
            "-B",
            "-pl",
            "trading-app",
            "-am",
            "-DskipTests",
            "package",
        ],
        cwd=repo_root,
        env=os.environ.copy(),
        secrets=secrets,
        timeout=900,
        label="maven package",
    )
    if result.returncode != 0:
        raise DeployError(
            "maven package failed:\n"
            + readiness.excerpt(readiness.combined_output(result), max_lines=20)
        )
    print("build: maven package ok")


def build_image(repo_root: Path, values: dict[str, str], port: str, secrets: list[str]) -> None:
    result = readiness.run_sanitized(
        compose_command(repo_root) + ["build"],
        cwd=repo_root,
        env=compose_env(values, port),
        secrets=secrets,
        timeout=600,
        label="compose build",
    )
    if result.returncode != 0:
        raise DeployError(
            "compose build failed:\n"
            + readiness.excerpt(readiness.combined_output(result))
        )
    print("build: app image ok")


def run_app_job(repo_root: Path, values: dict[str, str], port: str, secrets: list[str]) -> None:
    result = readiness.run_sanitized(
        compose_command(repo_root) + ["run", "--rm", "app"],
        cwd=repo_root,
        env=compose_env(values, port),
        secrets=secrets,
        timeout=180,
        label="app readiness job",
    )
    output = readiness.redact(readiness.combined_output(result), secrets)
    ready = any(line.strip() == APP_JOB_MARKER for line in output.splitlines())
    if result.returncode != 0 or not ready:
        categories = sorted(set(re.findall(r"DB_[A-Z_]+", output)))
        category_text = f" categories={','.join(categories)}" if categories else ""
        raise DeployError(
            f"app readiness job failed{category_text}:\n{readiness.excerpt(output)}"
        )
    print(f"app: {APP_JOB_MARKER} role={APP_ROLE}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--env-file",
        type=Path,
        required=True,
        help="owner-only env file holding the four MARKET_DATA_DB_* passwords",
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="reuse the existing jar and image instead of running maven package and compose build",
    )
    args = parser.parse_args(argv)
    repo_root = Path(__file__).resolve().parents[2]
    try:
        values, port, mode = readiness.load_env_file(args.env_file)
        secrets = [values[name] for name in readiness.REQUIRED_VARIABLES]
        print(
            f"env: owner-only file mode={mode:04o} required={len(readiness.REQUIRED_VARIABLES)} "
            "MARKET_DATA_DB_* variables present"
        )
        if args.skip_build:
            print("build: skipped (--skip-build)")
        else:
            package_jar(repo_root, secrets)
            build_image(repo_root, values, port, secrets)
        readiness.ensure_service(repo_root, values, port, secrets, start=True)
        jar = readiness.packaged_app_jar(repo_root)
        readiness.apply_migrations(repo_root, jar, values, port, secrets)
        run_app_job(repo_root, values, port, secrets)
        print(
            "local stack deploy OK: database healthy, migrations applied, "
            "app readiness job passed"
        )
    except readiness.OperatorError as error:
        print(f"deploy_local_stack failed: {error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("deploy_local_stack interrupted", file=sys.stderr)
        return 130
    return 0


if __name__ == "__main__":
    raise SystemExit(main())