# Development

This guide takes you from a fresh clone to a running build, a first replay, and the TimescaleDB path. It assumes you know Java and Docker. For what the platform is and how the modules fit, read [README.md](README.md) first.

## Prerequisites

- Java 25. [mise.toml](mise.toml) pins Temurin 25.0.5, so `mise install` at the repo root works if you use mise. Otherwise install any JDK 25 distribution.
- Docker with the Compose v2 plugin. You need it for the database path and for building the app image.
- Python 3.10 or newer. The operator scripts under `scripts/market-data/` use it.
- Maven is not required as a separate install. Use the wrapper `./mvnw`, which pins its own version.

## Build the project

Build the app jar first. This is the fastest path to something runnable:

```sh
./mvnw -B -pl trading-app -am package -DskipTests
```

The jar lands in `trading-app/target/`. Before you commit or open a pull request, run the verification suite. It checks formatting with Spotless, compiles with Error Prone, runs the unit tests, checks architecture rules, and enforces the JaCoCo coverage gate:

```sh
./mvnw -B -T 1C verify
```

Default verification takes about 2 to 4 minutes. It excludes the tests tagged `db` — the 27 classes that need Docker and a real database. To run those as the slow gate, add the `db-tests` profile:

```sh
./mvnw -B -T 1C -Pdb-tests verify
```

The full database suite takes about 75 to 80 minutes, dominated by `TimescaleReplayIntegrationTest` (about 68 minutes on the 35,640-bar synthetic fixture). Prefer targeted `-Dtest=` runs for individual database tests. Run the slow gate at checkpoints, not after every edit.

## Run your first replay

No database or network is needed. The committed synthetic fixture under `data/synthetic/valid-session/` drives a full replay:

```sh
java -jar trading-app/target/trading-app-0.1.0-SNAPSHOT.jar \
  --trading.market-data.start=2026-01-15T14:30:00Z \
  --trading.market-data.end=2026-01-15T21:00:00Z \
  --trading.market-data.csv-path=data/synthetic/valid-session/bars.csv \
  --trading.market-data.instrument-metadata-path=data/synthetic/valid-session/instruments.yaml \
  --trading.market-data.calendar-path=data/synthetic/valid-session/calendar.yaml \
  --trading.market-data.contract-id=MNQ-SYNTHETIC \
  --trading.market-data.timeframes=1m \
  --trading.market-data.calendar-revision=2026-01 \
  --trading.market-data.results-directory=target/dev-results
```

You should see one `Snapshot watermark=...` line per closed minute bar, then `ReplayCompleted orders=0`, and exit code 0. The run writes `manifest.json` into the results directory. Watermarks print in New York time with the effective UTC offset; event ordering stays in UTC.

To run the same replay inside the Docker image with networking disabled, follow [Packaged offline fixture replay](README.md#packaged-offline-fixture-replay) in the README.

## Run with TimescaleDB

The database path needs an owner-only env file with four passwords. Create it once, outside the repo:

```sh
install -m 600 /dev/null /tmp/opencode/tp-m1-db.env
```

Fill the file with non-empty values for `MARKET_DATA_DB_ADMIN_PASSWORD`, `MARKET_DATA_DB_MIGRATOR_PASSWORD`, `MARKET_DATA_DB_READER_PASSWORD`, and `MARKET_DATA_DB_WRITER_PASSWORD`. The runbook [TP-M1 local TimescaleDB runbook](docs/plans/2026-12-21-tp-m1-local-db-runbook.md) documents the template and the password workflow.

Then deploy the full local stack. The script packages the jar, builds the image, starts the pinned TimescaleDB, applies migrations V001 through V008, and runs the app container as a one-shot readiness job:

```sh
python3 scripts/market-data/deploy_local_stack.py --env-file /tmp/opencode/tp-m1-db.env
```

The last line should read `local stack deploy OK: database healthy, migrations applied, app readiness job passed`. Add `--skip-build` to reuse the existing jar and image while you iterate.

Two variants, when you do not need the whole flow:

- Database only, with both roles verified from the host: `python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env`.
- Stop the stack: `docker compose --env-file /tmp/opencode/tp-m1-db.env -f compose.timescaledb.yaml down`.

Database files persist as host files under `data/timescaledb`, which is gitignored. The directory is owned by the container's postgres account with mode `0700`, so removing it to reset the dataset needs `sudo`.

## Your edit-and-test loop

1. Run the focused test class first. For example:

   ```sh
   ./mvnw -B -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test
   ```

2. Apply Google Java Format after editing Java files: `./mvnw spotless:apply`.
3. Run `./mvnw -B -T 1C verify` before you commit. This runs unit tests only; database tests are tagged `db` and excluded by default. If your change touches database-backed behavior, also run the affected classes with the slow gate, for example `./mvnw -B -Pdb-tests -pl trading-app -am -Dtest=DatabaseReadinessTest -Dsurefire.failIfNoSpecifiedTests=false test`.

## Scope and conventions

- This repo is a `BACKTEST`-only proof of concept. It never connects to a broker and never places live or paper orders. [AGENTS.md](AGENTS.md) states the binding rules.
- Every commit message uses Conventional Commits: `<type>(<scope>): <description>`, with a type such as `feat`, `fix`, `test`, or `docs`.
- Read [docs/code-guidelines.md](docs/code-guidelines.md) before you change Java code. It covers SOLID rules, the ~150-line class limit, and dependency injection.
- Module dependencies follow the [build and module boundaries ADR](architecture/adr/0001-java-build-and-module-boundaries.md). Keep `trading-core` JDK-only.
- Before you implement a behavior change, check `openspec/specs/` and any related change under `openspec/changes/`.
- Raw vendor payloads must never be committed. The fetch script below writes to `data/massive-fetch/`, which is gitignored.

## Optional: fetch vendor market data

`scripts/market-data/fetch_massive_aggs.py` pulls raw historical bars from Massive for one ticker and one UTC window. Credentials come from an owner-only env file or the `MASSIVE_API_KEY` environment variable:

```sh
python3 scripts/market-data/fetch_massive_aggs.py \
  --ticker MNQZ6 --start 2026-11-24 --end 2026-11-25 \
  --env-file /tmp/opencode/massive.env
```

The default 15-second page delay honors the provider's ~4-requests-per-minute contract. Run the script with `--help` for the full flag list. This is a raw capture tool. It does not load data into the database or reconcile anything.

## Where to dig deeper

- [README.md](README.md): module map, architecture diagram, build, replay, and database readiness.
- [trading-app/README.md](trading-app/README.md): the composition root, profiles, and market-data adapters. Each module has a README of its own.
- [TP-M1 local TimescaleDB runbook](docs/plans/2026-12-21-tp-m1-local-db-runbook.md): the durable database operator workflow, including troubleshooting.
- [AGENTS.md](AGENTS.md): binding rules for agents and operators, including verification commands.