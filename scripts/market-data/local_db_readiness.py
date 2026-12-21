#!/usr/bin/env python3
"""Operate and verify the local TP-M1 TimescaleDB service without exposing secrets."""

from __future__ import annotations

import argparse
import json
import os
import re
import stat
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path, PurePosixPath

REQUIRED_VARIABLES = (
    "MARKET_DATA_DB_ADMIN_PASSWORD",
    "MARKET_DATA_DB_MIGRATOR_PASSWORD",
    "MARKET_DATA_DB_READER_PASSWORD",
    "MARKET_DATA_DB_WRITER_PASSWORD",
)
EXPECTED_FLYWAY_VERSION = "12.11.0"
DEFAULT_PORT = "5432"


class OperatorError(RuntimeError):
    """Raised when the local database workflow cannot reach a ready state."""


def redact(text: str, secrets: list[str]) -> str:
    for secret in secrets:
        if secret:
            text = text.replace(secret, "<redacted>")
    return text


def load_env_file(path: Path) -> tuple[dict[str, str], str, int]:
    if not path.is_file():
        raise OperatorError(f"env file missing: {path}")
    info = path.stat()
    if info.st_uid != os.geteuid():
        raise OperatorError(
            f"env file {path} is owned by uid {info.st_uid}, expected {os.geteuid()}"
        )
    mode = stat.S_IMODE(info.st_mode)
    if mode & 0o077:
        raise OperatorError(
            f"env file {path} is not owner-only (mode {mode:04o}); run: chmod 600 {path}"
        )
    values: dict[str, str] = {}
    for line_number, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[len("export ") :].strip()
        if "=" not in line:
            raise OperatorError(
                f"env file {path} line {line_number}: expected KEY=VALUE"
            )
        key, value = line.split("=", 1)
        key = key.strip()
        if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", key):
            raise OperatorError(
                f"env file {path} line {line_number}: invalid variable name"
            )
        if key in values:
            raise OperatorError(
                f"env file {path} line {line_number}: duplicate variable {key}"
            )
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        values[key] = value
    missing = [name for name in REQUIRED_VARIABLES if not values.get(name)]
    if missing:
        raise OperatorError(
            "env file is missing required non-empty variables: " + ", ".join(missing)
        )
    port = values.get("MARKET_DATA_DB_PORT") or os.environ.get(
        "MARKET_DATA_DB_PORT"
    ) or DEFAULT_PORT
    if not port.isdigit() or not 1 <= int(port) <= 65535:
        raise OperatorError("MARKET_DATA_DB_PORT must be an integer between 1 and 65535")
    return values, port, mode


def run_sanitized(
    command: list[str],
    *,
    cwd: Path,
    env: dict[str, str],
    secrets: list[str],
    timeout: int,
    label: str,
) -> subprocess.CompletedProcess[str]:
    try:
        return subprocess.run(
            command,
            cwd=cwd,
            env=env,
            text=True,
            capture_output=True,
            timeout=timeout,
            check=False,
        )
    except FileNotFoundError:
        raise OperatorError(
            f"{label}: executable not found: {command[0]}"
        ) from None
    except subprocess.TimeoutExpired:
        raise OperatorError(f"{label}: timed out after {timeout}s") from None
    except OSError as error:
        raise OperatorError(
            redact(f"{label}: {type(error).__name__}: {error}", secrets)
        ) from None


def combined_output(result: subprocess.CompletedProcess[str]) -> str:
    return (result.stdout or "") + (result.stderr or "")


def excerpt(text: str, max_lines: int = 12) -> str:
    lines = [line for line in text.splitlines() if line.strip()]
    return "\n".join(lines[-max_lines:])


def ensure_service(
    repo_root: Path, values: dict[str, str], port: str, secrets: list[str], start: bool
) -> None:
    compose_file = repo_root / "compose.timescaledb.yaml"
    compose = ["docker", "compose", "-f", str(compose_file)]
    compose_env = os.environ.copy()
    for name in REQUIRED_VARIABLES:
        compose_env[name] = values[name]
    compose_env["MARKET_DATA_DB_PORT"] = port
    context = run_sanitized(
        ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"],
        cwd=repo_root, env=compose_env, secrets=secrets, timeout=30, label="docker context",
    )
    if (context.returncode != 0 or not context.stdout.strip().startswith("unix://")
            or not compose_env.get("DOCKER_HOST", "unix://").startswith("unix://")):
        raise OperatorError("TimescaleDB requires a local Docker socket")
    if start:
        result = run_sanitized(
            compose + ["up", "-d", "--wait"],
            cwd=repo_root,
            env=compose_env,
            secrets=secrets,
            timeout=180,
            label="compose",
        )
        if result.returncode != 0:
            detail = redact(excerpt(combined_output(result)), secrets)
            raise OperatorError(f"compose up --wait failed:\n{detail}")
        print("compose: up --wait ok")
    else:
        print("compose: start skipped (--no-start)")

    container_result = run_sanitized(
        compose + ["ps", "-q", "timescaledb"],
        cwd=repo_root,
        env=compose_env,
        secrets=secrets,
        timeout=30,
        label="compose",
    )
    container_id = container_result.stdout.strip()
    if container_result.returncode != 0 or not container_id:
        raise OperatorError(
            "service timescaledb is not running; start it with "
            "docker compose -f compose.timescaledb.yaml up -d --wait"
        )

    inspect_result = run_sanitized(
        [
            "docker",
            "inspect",
            "--format",
            "{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}no-healthcheck{{end}}",
            container_id,
        ],
        cwd=repo_root,
        env=compose_env,
        secrets=secrets,
        timeout=30,
        label="docker inspect",
    )
    if inspect_result.returncode != 0:
        raise OperatorError(
            "could not inspect timescaledb container: "
            + redact(excerpt(combined_output(inspect_result)), secrets)
        )
    status_parts = inspect_result.stdout.strip().split()
    if status_parts[:2] != ["running", "healthy"]:
        raise OperatorError(
            f"timescaledb container is not running healthy: {' '.join(status_parts)}"
        )

    image_result = run_sanitized(
        ["docker", "inspect", "--format", "{{.Config.Image}}", container_id],
        cwd=repo_root,
        env=compose_env,
        secrets=secrets,
        timeout=30,
        label="docker inspect",
    )
    image = image_result.stdout.strip()
    configured = run_sanitized(
        compose + ["config", "--images"],
        cwd=repo_root, env=compose_env, secrets=secrets, timeout=30, label="compose config",
    )
    expected = configured.stdout.strip().removeprefix("docker.io/")
    if (configured.returncode != 0 or image_result.returncode != 0
            or not re.fullmatch(r"timescale/timescaledb:[^@\s]+@sha256:[0-9a-f]{64}", expected)
            or image.removeprefix("docker.io/") != expected):
        raise OperatorError("timescaledb container image does not match the Compose pin")
    bindings = run_sanitized(
        ["docker", "inspect", "--format", "{{json .NetworkSettings.Ports}}", container_id],
        cwd=repo_root, env=compose_env, secrets=secrets, timeout=30, label="docker inspect ports",
    )
    try:
        actual_ports = json.loads(bindings.stdout)
    except json.JSONDecodeError:
        actual_ports = None
    if bindings.returncode != 0 or actual_ports != {
        "5432/tcp": [{"HostIp": "127.0.0.1", "HostPort": str(int(port))}]
    }:
        raise OperatorError("timescaledb container does not publish the requested loopback port")
    print(f"service: timescaledb status=healthy image=2.23.1-pg17 port={port}")


def packaged_app_jar(repo_root: Path) -> Path:
    candidates = sorted(
        path
        for path in (repo_root / "trading-app" / "target").glob("trading-app-*.jar")
        if not path.name.endswith("-sources.jar")
        and not path.name.endswith("-javadoc.jar")
        and not path.name.endswith("-tests.jar")
    )
    if not candidates:
        raise OperatorError(
            "packaged app jar missing under trading-app/target; build it with: "
            "./mvnw -B -pl trading-app -am package -DskipTests"
        )
    return candidates[-1]


def apply_migrations(
    repo_root: Path,
    jar: Path,
    values: dict[str, str],
    port: str,
    secrets: list[str],
) -> None:
    try:
        archive = zipfile.ZipFile(jar)
    except (OSError, zipfile.BadZipFile):
        raise OperatorError(
            f"could not read packaged app jar {jar}; rebuild it with: "
            "./mvnw -B -pl trading-app -am package -DskipTests"
        ) from None
    with archive:
        migration_files = [
            name for name in archive.namelist()
            if re.fullmatch(r"BOOT-INF/classes/db/marketdata/V[^/]+\.sql", name)
        ]
        if not migration_files:
            raise OperatorError("no market-data migrations in the packaged application")
        entries = {
            PurePosixPath(name).name: name
            for name in archive.namelist()
            if name.startswith("BOOT-INF/lib/") and name.endswith(".jar")
        }
        core_jars = [name for name in entries if name.startswith("flyway-core-")]
        postgres_jars = [
            name for name in entries if name.startswith("flyway-database-postgresql-")
        ]
        if len(core_jars) != 1 or len(postgres_jars) != 1:
            raise OperatorError(
                f"packaged app jar does not contain pinned Flyway {EXPECTED_FLYWAY_VERSION} jars"
            )
        version = core_jars[0][len("flyway-core-") : -len(".jar")]
        if version != EXPECTED_FLYWAY_VERSION:
            raise OperatorError(
                f"packaged Flyway version {version} does not match expected "
                f"{EXPECTED_FLYWAY_VERSION}; rebuild the app jar from the pinned dependencies"
            )
        if postgres_jars[0] != f"flyway-database-postgresql-{version}.jar":
            raise OperatorError(
                "packaged Flyway PostgreSQL support version does not match core"
            )
        with tempfile.TemporaryDirectory(prefix="tp-m1-flyway-") as temp_dir:
            temp_path = Path(temp_dir)
            migrations_dir = temp_path / "migrations"
            migrations_dir.mkdir()
            for entry in migration_files:
                (migrations_dir / PurePosixPath(entry).name).write_bytes(archive.read(entry))
            for basename, entry in entries.items():
                (temp_path / basename).write_bytes(archive.read(entry))
            helper = repo_root / "scripts" / "market-data" / "FlywayMigrate.java"
            flyway_env = os.environ.copy()
            flyway_env.update(
                {
                    "FLYWAY_URL": f"jdbc:postgresql://127.0.0.1:{port}/market_data",
                    "FLYWAY_USER": "market_data_migrator",
                    "FLYWAY_PASSWORD": values["MARKET_DATA_DB_MIGRATOR_PASSWORD"],
                }
            )
            result = run_sanitized(
                [
                    "java",
                    "-cp",
                    f"{temp_path}/*",
                    str(helper),
                    str(migrations_dir),
                ],
                cwd=repo_root,
                env=flyway_env,
                secrets=secrets,
                timeout=180,
                label="Flyway migrate",
            )
    output = redact(combined_output(result), secrets)
    summary = next(
        (
            line.strip()
            for line in output.splitlines()
            if line.strip().startswith("FlywayMigration ")
        ),
        None,
    )
    if result.returncode != 0 or summary is None:
        raise OperatorError("Flyway migration failed:\n" + excerpt(output))
    print(f"migrations: Flyway {version} files={len(migration_files)} {summary}")


def verify_role(
    repo_root: Path,
    jar: Path,
    role: str,
    password: str,
    port: str,
    secrets: list[str],
) -> None:
    env = os.environ.copy()
    env["MARKET_DATA_DB_PASSWORD"] = password
    result = run_sanitized(
        [
            "java",
            "-Duser.timezone=UTC",
            "-jar",
            str(jar),
            "--trading.profile=timescaledb",
            "--trading.database.host=127.0.0.1",
            f"--trading.database.port={port}",
            "--trading.database.name=market_data",
            f"--trading.database.role={role}",
        ],
        cwd=repo_root,
        env=env,
        secrets=secrets,
        timeout=90,
        label=f"readiness {role}",
    )
    output = redact(combined_output(result), secrets)
    ready = any(
        line.strip() == "DatabaseReady profile=timescaledb"
        for line in output.splitlines()
    )
    if result.returncode != 0 or not ready:
        categories = sorted(set(re.findall(r"DB_[A-Z_]+", output)))
        category_text = f" categories={','.join(categories)}" if categories else ""
        raise OperatorError(
            f"readiness failed for {role}{category_text}:\n{excerpt(output)}"
        )
    print(
        f"readiness: role={role} status=pass output=DatabaseReady profile=timescaledb"
    )


def run_focused_tests(repo_root: Path, secrets: list[str]) -> None:
    result = run_sanitized(
        [
            str(repo_root / "mvnw"),
            "-B",
            "-pl",
            "trading-app",
            "-am",
            "-Dtest=DatabaseProfileStartupTest",
            "-Dsurefire.failIfNoSpecifiedTests=false",
            "test",
        ],
        cwd=repo_root,
        env=os.environ.copy(),
        secrets=secrets,
        timeout=600,
        label="DatabaseProfileStartupTest",
    )
    output = redact(combined_output(result), secrets)
    summary = re.search(
        r"(Tests run: ([1-9]\d*), Failures: 0, Errors: 0, Skipped: 0), .*?"
        r"-- in com\.melg\.trading\.app\.DatabaseProfileStartupTest\b", output
    )
    if result.returncode != 0:
        raise OperatorError(
            "DatabaseProfileStartupTest failed:\n" + excerpt(output, max_lines=20)
        )
    if summary is None:
        raise OperatorError(
            "DatabaseProfileStartupTest produced no test summary:\n"
            + excerpt(output, max_lines=20)
        )
    print(f"tests: DatabaseProfileStartupTest {summary.group(1)}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--env-file",
        type=Path,
        required=True,
        help="owner-only env file holding the four MARKET_DATA_DB_* passwords",
    )
    parser.add_argument(
        "--no-start",
        action="store_true",
        help="skip docker compose up and require an already healthy service",
    )
    parser.add_argument(
        "--no-migrate",
        action="store_true",
        help="skip the Flyway migration step",
    )
    parser.add_argument(
        "--run-tests",
        action="store_true",
        help="run the focused DatabaseProfileStartupTest after readiness",
    )
    args = parser.parse_args(argv)
    repo_root = Path(__file__).resolve().parents[2]
    try:
        values, port, mode = load_env_file(args.env_file)
        secrets = [values[name] for name in REQUIRED_VARIABLES]
        print(
            f"env: owner-only file mode={mode:04o} required={len(REQUIRED_VARIABLES)} "
            "MARKET_DATA_DB_* variables present"
        )
        ensure_service(repo_root, values, port, secrets, start=not args.no_start)
        jar = packaged_app_jar(repo_root)
        if args.no_migrate:
            print("migrations: skipped (--no-migrate)")
        else:
            apply_migrations(repo_root, jar, values, port, secrets)
        verify_role(
            repo_root,
            jar,
            "market_data_reader",
            values["MARKET_DATA_DB_READER_PASSWORD"],
            port,
            secrets,
        )
        verify_role(
            repo_root,
            jar,
            "market_data_writer",
            values["MARKET_DATA_DB_WRITER_PASSWORD"],
            port,
            secrets,
        )
        if args.run_tests:
            run_focused_tests(repo_root, secrets)
        print("TP-M1 local database readiness OK")
    except OperatorError as error:
        print(f"local_db_readiness failed: {error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("local_db_readiness interrupted", file=sys.stderr)
        return 130
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
