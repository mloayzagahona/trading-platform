# TP-M1 Local TimescaleDB Runbook

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone | TP-M1.0 / local TimescaleDB readiness (U3) |
| Branch | `feature/tp-m1-plan` |
| Scope | Local `BACKTEST`-only POC database on loopback; no broker, paper trading, or live orders |
| Operator script | `scripts/market-data/local_db_readiness.py` + `scripts/market-data/FlywayMigrate.java` |
| Status | Verified 2026-12-21: PostgreSQL 17.6, TimescaleDB 2.23.1, migrations V001–V007, reader/writer pass, `DatabaseProfileStartupTest` 14/14 |

## 1. Purpose and guardrails

This runbook starts the pinned local TimescaleDB service, applies the packaged
market-data migrations, and verifies both operational roles without exposing
passwords. The script is safe to rerun: compose converges the service, Flyway
reports `executed=0` when V001–V007 are already applied, and readiness checks
only read metadata and grants.

No password value belongs in the repository, this document, command line
arguments, or output. The four passwords live only in an owner-only env file
outside the repository. The script redacts secret values from all failure
output and never prints them.

## 2. Prerequisites

- Docker daemon and Docker Compose v2 (`docker compose version`).
- Java 25 (`java -version`) on `PATH`.
- Maven wrapper `./mvnw` from the repository root.
- A built application jar containing the packaged migrations and pinned Flyway
  12.11.0 libraries:

  ```sh
  ./mvnw -B -pl trading-app -am package -DskipTests
  # or after full verification:
  ./mvnw -B verify
  ```

- Loopback port `5432` free, or an explicit `MARKET_DATA_DB_PORT` override.
- The compose file pins `docker.io/timescale/timescaledb:2.23.1-pg17` by digest
  `sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31`.
  The script checks that the running container uses this pinned image.
- Flyway CLI is not required. The script uses the Flyway 12.11.0 jars inside the
  built `trading-app` jar and runs `scripts/market-data/FlywayMigrate.java`
  against the migrations in `trading-app/src/main/resources/db/marketdata`.
  No unpinned download is needed.

## 3. Secret handling and env file template

Store the four local passwords in an owner-only env file outside the repository.
The script requires mode without group/other permission bits (for example
`0600`) and ownership by the current user.

Template with placeholders only (replace every `<...>` placeholder locally; never
commit the filled file):

```dotenv
MARKET_DATA_DB_ADMIN_PASSWORD=<local-admin-password>
MARKET_DATA_DB_MIGRATOR_PASSWORD=<local-migrator-password>
MARKET_DATA_DB_READER_PASSWORD=<local-reader-password>
MARKET_DATA_DB_WRITER_PASSWORD=<local-writer-password>
# Optional loopback host port; defaults to 5432.
# MARKET_DATA_DB_PORT=5432
```

Create the file with owner-only permissions, for example:

```sh
install -m 600 /dev/null /tmp/opencode/tp-m1-db.env
$EDITOR /tmp/opencode/tp-m1-db.env
chmod 600 /tmp/opencode/tp-m1-db.env
```

Generate four distinct random passwords locally if needed, for example with a
password manager or `python3 -c 'import secrets; print(secrets.token_urlsafe(24))'`.
Keep the env file outside the git worktree (the verified environment uses
`/tmp/opencode/tp-m1-db.env`) and never paste its values into terminal output,
chat, logs, or commits.

`scripts/market-data/bootstrap.sql` reads these role passwords only during first
initialization of an empty Docker volume (`/docker-entrypoint-initdb.d`). It does
not re-run on an existing volume; changing the env file alone after a role has
been created does not rotate the database password. See section 6.

## 4. One-command readiness check

```sh
python3 scripts/market-data/local_db_readiness.py \
  --env-file /tmp/opencode/tp-m1-db.env
```

The script performs these steps in order:

1. Refuses a missing, non-owner-only, or malformed env file; requires the four
   non-empty `MARKET_DATA_DB_*_PASSWORD` variables without printing values.
2. Runs `docker compose -f compose.timescaledb.yaml up -d --wait` (skip with
   `--no-start`), then checks the container is `running healthy` with the pinned
   image.
3. Locates the packaged `trading-app` jar, verifies its Flyway core and
   PostgreSQL support jars are version `12.11.0`, reads the seven packaged
   migrations, and runs Flyway `migrate` plus validation as
   `market_data_migrator`. Existing migrations are a no-op.
4. Runs the packaged readiness CLI as `market_data_reader` and then
   `market_data_writer`, supplying that role's password through the
   `MARKET_DATA_DB_PASSWORD` environment variable only. Each role must exit `0`
   and print `DatabaseReady profile=timescaledb`.
5. Optionally runs the focused startup test with `--run-tests`.

Other flags: `--no-start` requires an already healthy service; `--no-migrate`
skips Flyway. Every failure exits non-zero with an actionable message and
redacted subprocess output.

Expected sanitized output on an already migrated database is the canonical transcript in §8.

On the first initialization of an empty volume, `executed=7` and the target
version is `007`. On later runs, `executed=0` with `applied=001,002,003,004,005,006,007`
and `validated=true` is the expected migration version check. Run with
`--run-tests` to append the focused test result:

```sh
python3 scripts/market-data/local_db_readiness.py \
  --env-file /tmp/opencode/tp-m1-db.env --run-tests
```

## 5. Direct operator commands

These direct commands are for inspection or troubleshooting. The one-command
script is the supported path.

### Compose service

```sh
docker compose --env-file /tmp/opencode/tp-m1-db.env \
  -f compose.timescaledb.yaml up -d --wait
docker compose --env-file /tmp/opencode/tp-m1-db.env \
  -f compose.timescaledb.yaml ps
```

`docker compose` requires the four password variables for interpolation, so
pass the owner-only env file with `--env-file` rather than exporting values in
an interactive shell.

### Server and migration version check

```sh
docker compose --env-file /tmp/opencode/tp-m1-db.env \
  -f compose.timescaledb.yaml exec -T timescaledb \
  psql -w -U postgres -d market_data -tAc \
  "select current_setting('server_version'), current_setting('TimeZone'),
     (select extversion from pg_extension where extname='timescaledb');"
```

Expected output: `17.6|UTC|2.23.1`.

```sh
docker compose --env-file /tmp/opencode/tp-m1-db.env \
  -f compose.timescaledb.yaml exec -T timescaledb \
  psql -w -U postgres -d market_data -tAc \
  "select version, description, success
     from market_data.flyway_schema_history order by installed_rank;"
```

Expected rows: `001` through `007`, all with `success = t`, matching the seven
packaged migrations:

```text
001|dataset registry|t
002|m1 staging|t
003|controlled m1 staging|t
004|aggregate buckets|t
005|roll map|t
006|snapshot publication|t
007|revocable access|t
```

### Migration mechanism

The script extracts the packaged `BOOT-INF/lib` jars from
`trading-app/target/trading-app-*.jar` into a temporary directory, sets
`FLYWAY_URL=jdbc:postgresql://127.0.0.1:<port>/market_data`,
`FLYWAY_USER=market_data_migrator`, and `FLYWAY_PASSWORD` from the owner-only
env file, then runs `scripts/market-data/FlywayMigrate.java` with Flyway's
`filesystem:trading-app/src/main/resources/db/marketdata` location,
`defaultSchema=market_data`, and `createSchemas=false`. The helper prints
`FlywayMigration executed=<n> applied=<versions> validated=true`; bootstrap
creation of the `market_data` schema and roles remains the job of
`scripts/market-data/bootstrap.sql` on first container init.

If a pinned Flyway CLI `12.11.0` with PostgreSQL support is installed locally,
the README's equivalent command is:

```sh
FLYWAY_URL="jdbc:postgresql://127.0.0.1:${MARKET_DATA_DB_PORT:-5432}/market_data" \
FLYWAY_USER=market_data_migrator \
FLYWAY_PASSWORD="$MARKET_DATA_DB_MIGRATOR_PASSWORD" \
flyway -defaultSchema=market_data -createSchemas=false \
  -locations=filesystem:trading-app/src/main/resources/db/marketdata migrate
```

### Readiness CLI per role

The script runs both roles automatically. To run a single role manually without
writing the password on the command line, read it from the owner-only file into
the child environment only:

```sh
MARKET_DATA_DB_PASSWORD="$(sed -n 's/^MARKET_DATA_DB_READER_PASSWORD=//p' /tmp/opencode/tp-m1-db.env)" \
java -Duser.timezone=UTC -jar trading-app/target/trading-app-0.1.0-SNAPSHOT.jar \
  --trading.profile=timescaledb \
  --trading.database.host=127.0.0.1 \
  --trading.database.port="${MARKET_DATA_DB_PORT:-5432}" \
  --trading.database.name=market_data \
  --trading.database.role=market_data_reader
```

Expected final line: `DatabaseReady profile=timescaledb`, exit `0`. For the
writer, substitute `MARKET_DATA_DB_WRITER_PASSWORD` and
`--trading.database.role=market_data_writer`.

### Focused startup test

```sh
./mvnw -B -pl trading-app -am \
  -Dtest=DatabaseProfileStartupTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: `Tests run: 14, Failures: 0, Errors: 0, Skipped: 0`.

### TP-M1 writer rights manifest

> **RETIRED 2026-12-24** — the 2026-12-24 maintainer ruling
> ([ruling record](2026-12-24-tp-m1-rights-ceremony-removal-ruling.md)) removed the
> platform's rights ceremony: the `--trading.tp-m1.rights-manifest` property, the
> `RightsManifestLoader`/`ManifestRightsResolver` wiring, and the rights-window fields
> were removed in the removal wave (commit `590eed5`). This section is retained as the
> historical operator record; writers start and publish without any rights-manifest
> configuration.

The TP-M1 writer resolves publication rights from an operator-maintained YAML
manifest. Pass its path with the writer property:

```sh
--trading.tp-m1.rights-manifest=<absolute path to manifest.yaml>
```

Store the manifest under the gitignored `data/licensed/` directory. Use an
absolute path and owner-only permissions (for example `chmod 600`). Example
schema with synthetic placeholders:

```yaml
rights:
  - reference: "<rights-reference>"
    source: "<rights-source>"
    account: "<rights-account>"
    validFrom: "<valid-from-ISO-8601-UTC>"
    validUntil: "<valid-until-ISO-8601-UTC>"
```

Behavior:

- Unset or blank property fails closed at publication with `PUBLICATION_INVALID`;
  the writer still starts.
- Unreadable or malformed manifest fails loudly at startup.
- The manifest is loaded once when the writer host bean is constructed and is
  not hot-reloaded; restart the process after edits. Changes are not applied
  while the process runs.
- Digest pinning via `RightsManifestLoader.loadPinned` exists in the loader but
  is not wired into composition (REQ-M1LCG-007, Proposed).

## 6. Credential rotation

Rotate the database role first, then update the owner-only env file so both
match. Use the container's local `psql` session and the interactive `\password`
meta-command so the new value is not stored in shell history or command
arguments:

```sh
docker compose --env-file /tmp/opencode/tp-m1-db.env \
  -f compose.timescaledb.yaml exec timescaledb \
  psql -U postgres -d market_data
```

Inside `psql`, run `\password market_data_reader` (or
`market_data_writer`, `market_data_migrator`, or `postgres`), enter the new
password twice when prompted, then `\q`. Update the corresponding placeholder in
the owner-only env file using an editor that preserves mode `0600`, confirm
`chmod 600`, and rerun the readiness script. `bootstrap.sql` does not rerun on
an existing volume; do not rely on editing the env file to change role
passwords.

The compose `POSTGRES_PASSWORD` value is used only when initializing an empty
volume. Keep the admin env entry aligned with the `postgres` role password for
future environment consistency. If the env file and database passwords diverge,
reset the affected role with `\password` and rerun the readiness script.

A full local reset (`docker compose ... down`, then remove the host data
directory `data/timescaledb` — or whatever `MARKET_DATA_DB_DATA_DIR` points to —
then `up -d --wait`) deletes the local database files and reruns `bootstrap.sql`
followed by migrations. The directory is owned by the container's postgres
account with mode `0700`; use `sudo` if your account cannot remove it. A reset
is destructive and is only for a disposable local POC dataset.

## 7. Troubleshooting

| Symptom | Action |
|---|---|
| `env file missing` | Create the owner-only env file from the section 3 template. |
| `env file ... is not owner-only` | Run `chmod 600 /tmp/opencode/tp-m1-db.env`; verify ownership matches the operator account. |
| `env file is missing required non-empty variables` | Fill the named placeholders; the error lists variable names only. |
| Compose port bind error | Set `MARKET_DATA_DB_PORT` to a free local port in the env file (or environment) and rerun; Compose and readiness both use it. |
| `service timescaledb is not running` or unhealthy | Inspect `docker compose --env-file ... -f compose.timescaledb.yaml ps` and `... logs timescaledb`; confirm the Docker daemon is running, then rerun without `--no-start`. |
| `timescaledb container image does not match pinned` | Restore the pinned image reference in `compose.timescaledb.yaml`; do not run an unpinned image. |
| `packaged app jar missing` | Build with `./mvnw -B -pl trading-app -am package -DskipTests`. |
| `packaged Flyway version ... does not match` | Rebuild the jar from the pinned dependencies; the script requires Flyway `12.11.0`. |
| `Flyway migration failed` or validation failure | Keep the existing schema unchanged; inspect `flyway_schema_history`, rebuild the jar, and rerun the script with migration enabled. Only intentionally reset the disposable local dataset by removing the host data directory (section 6) if schema history is corrupt. |
| Readiness `DB_UNREACHABLE` | Confirm container health and loopback port; check `MARKET_DATA_DB_PORT`. |
| Readiness `DB_ROLE` | Role password in the env file does not match the database, or grants drifted; rotate with `\password`, update the env file, and rerun. |
| Readiness `DB_SCHEMA` | Migrations V001–V007 are missing or not validated; rerun the script without `--no-migrate`. |
| Readiness `DB_INCOMPATIBLE` or `DB_TIMEZONE` | Confirm the pinned `timescaledb:2.23.1-pg17` image and compose `command: ["postgres", "-c", "timezone=UTC"]` are unchanged. |
| Readiness `DB_ENDPOINT_NOT_LOCAL` | Use `127.0.0.1` and the local loopback port only. |
| `DatabaseProfileStartupTest` fails | Run the focused command in section 5 and inspect its sanitized failure output; recheck prerequisites and jar freshness. |

## 8. Verified status and sanitized command evidence

Evidence for this run and the full TP-M1 verification/offline smoke is cross-checked and recorded in [TP-M1 command evidence](2026-12-21-tp-m1-command-evidence.md).

Verified on 2026-12-21 against the current local service:

- Container `trading-platform-timescaledb-1` running `healthy` on
  `127.0.0.1:5432` with the pinned `timescale/timescaledb:2.23.1-pg17` digest.
- PostgreSQL `17.6`, TimescaleDB `2.23.1`, session TimeZone `UTC`.
- Flyway 12.11.0 applied `V001`–`V007` as `market_data_migrator`; rerun reported
  `executed=0`, `applied=001,002,003,004,005,006,007`, `validated=true`; no
  schema or data mutation.
- `market_data_reader` and `market_data_writer` both reported
  `DatabaseReady profile=timescaledb`, exit `0`.
- `DatabaseProfileStartupTest` passed 14 tests, 0 failures, 0 errors, 0 skipped.
- Env file `/tmp/opencode/tp-m1-db.env` is mode `0600`, outside the repository;
  no secret values appear in the repository or in the captured output below.

### Sanitized evidence

```text
$ stat -c '%a %n' /tmp/opencode/tp-m1-db.env
600 /tmp/opencode/tp-m1-db.env

$ python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env
env: owner-only file mode=0600 required=4 MARKET_DATA_DB_* variables present
compose: up --wait ok
service: timescaledb status=healthy image=2.23.1-pg17 port=5432
migrations: Flyway 12.11.0 files=7 FlywayMigration executed=0 applied=001,002,003,004,005,006,007 validated=true
readiness: role=market_data_reader status=pass output=DatabaseReady profile=timescaledb
readiness: role=market_data_writer status=pass output=DatabaseReady profile=timescaledb
TP-M1 local database readiness OK

$ python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env --no-start --no-migrate
env: owner-only file mode=0600 required=4 MARKET_DATA_DB_* variables present
compose: start skipped (--no-start)
service: timescaledb status=healthy image=2.23.1-pg17 port=5432
migrations: skipped (--no-migrate)
readiness: role=market_data_reader status=pass output=DatabaseReady profile=timescaledb
readiness: role=market_data_writer status=pass output=DatabaseReady profile=timescaledb
TP-M1 local database readiness OK

$ docker compose --env-file /tmp/opencode/tp-m1-db.env -f compose.timescaledb.yaml exec -T timescaledb psql -w -U postgres -d market_data -tAc "select current_setting('server_version'), current_setting('TimeZone'), (select extversion from pg_extension where extname='timescaledb');"
17.6|UTC|2.23.1

$ docker compose --env-file /tmp/opencode/tp-m1-db.env -f compose.timescaledb.yaml exec -T timescaledb psql -w -U postgres -d market_data -tAc "select version, description, success from market_data.flyway_schema_history order by installed_rank;"
001|dataset registry|t
002|m1 staging|t
003|controlled m1 staging|t
004|aggregate buckets|t
005|roll map|t
006|snapshot publication|t
007|revocable access|t

$ docker compose --env-file /tmp/opencode/tp-m1-db.env -f compose.timescaledb.yaml ps --format '{{.Name}} {{.State}} {{.Status}}'
trading-platform-timescaledb-1 running Up 2 hours (healthy)

# Secret scan over captured script output
secret_values_present_in_output= False

# Negative checks (dummy placeholders, no real secrets)
$ python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/dummy-insecure.env
local_db_readiness failed: env file /tmp/opencode/dummy-insecure.env is not owner-only (mode 0644); run: chmod 600 /tmp/opencode/dummy-insecure.env
exit=1

$ python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/dummy-missing.env
local_db_readiness failed: env file is missing required non-empty variables: MARKET_DATA_DB_READER_PASSWORD, MARKET_DATA_DB_WRITER_PASSWORD
exit=1
```

Focused startup test evidence (sanitized summary):

```text
$ python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env --run-tests
env: owner-only file mode=0600 required=4 MARKET_DATA_DB_* variables present
compose: up --wait ok
service: timescaledb status=healthy image=2.23.1-pg17 port=5432
migrations: Flyway 12.11.0 files=7 FlywayMigration executed=0 applied=001,002,003,004,005,006,007 validated=true
readiness: role=market_data_reader status=pass output=DatabaseReady profile=timescaledb
readiness: role=market_data_writer status=pass output=DatabaseReady profile=timescaledb
tests: DatabaseProfileStartupTest Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
TP-M1 local database readiness OK
```
