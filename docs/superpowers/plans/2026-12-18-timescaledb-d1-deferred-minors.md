# D1 Deferred Review Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prove P0 and P1 never initialize or connect to the database and make fresh-volume Compose startup wait for PostgreSQL's final TCP listener.

**Architecture:** Exercise normal application startup with an injected data-source creation probe and a data source that records connection attempts. Use an in-container TCP health check so Compose waits through PostgreSQL's socket-only bootstrap phase.

**Tech Stack:** Java 25, Spring Boot, PostgreSQL JDBC, JUnit 5, Docker Compose, Flyway.

**Spec:** [D1 UML + EARS specification](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), REQ-MDL-007 / AC-MDL-004; D1 review follow-up for fresh-volume readiness and Docker prerequisites.

## Global Constraints

- Base execution on `timescaledb-d1-local-readiness` at `809c5a9`. Preserve the existing working copy of the D1 plan and specs. This follow-up belongs to D1 and adds no D2 staging work.
- Keep the default path offline, local and `BACKTEST`-only. Use synthetic inputs and passwords. Preserve literal environment credential handling, endpoint validation before data-source creation, and the existing readiness checks.
- Keep the pinned PostgreSQL 17 / TimescaleDB 2.23.1 image, loopback-only host port binding, and separate Flyway 12.11.0 migration. Compose health means the final server accepts TCP; application readiness still requires migration and operational grants.
- Read `docs/code-guidelines.md`; use Java 25 and the root Maven wrapper.

## Review Focus

- The offline test must catch creation of an internal, unregistered data source and exercise both P0 and P1 through normal startup.
- The probe must detect a real call at both boundaries. The same test wiring must record a creation and a connection attempt when the database profile is deliberately selected.
- A fresh volume must reach `healthy` only when PostgreSQL accepts TCP. Waiting for health must be sufficient to attempt Flyway immediately, with no extra sleep or readiness retry.

### Task 1: Verify the offline data-source boundary

**Files:**
- Create `trading-app/src/main/java/com/melg/trading/app/DatabaseDataSourceFactory.java`.
- Modify `trading-app/src/main/java/com/melg/trading/app/DatabaseProfileConfiguration.java`.
- Modify `trading-app/src/test/java/com/melg/trading/app/DatabaseProfileStartupTest.java`.

**Interface:** Package-private `DatabaseDataSourceFactory` with `DataSource create(DatabaseProfileProperties properties)`. Keep its production implementation in `DatabaseProfileConfiguration`; the factory bean itself does not create a data source.

- [ ] Replace `offlineStartupDoesNotCreateDatasource` with `offlineReplayDoesNotCreateOrConnectToDatabase`, retaining both existing P0/P1 fixtures and their absent `trading.profile`. Run the application with an initializer registering a test factory as the primary candidate. Count `create` calls and override both `getConnection` overloads on its test `PGSimpleDataSource` to count calls and immediately throw `SQLException` without networking. Assert both counts are zero, output contains `ReplayCompleted orders=0` and exactly one snapshot, and the CSV case writes `manifest.json`.
- [ ] Add `selectedDatabaseProfileCallsBothProbeBoundaries` with `--trading.profile=timescaledb`, host `127.0.0.1`, port `5432`, database `market_data`, role `market_data_reader`, and no fixture settings. Use the same test initializer and require startup failure with `DB_UNREACHABLE` and exactly one creation and one connection call. This control must not depend on Docker or on an environment password.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=DatabaseProfileStartupTest -Dsurefire.failIfNoSpecifiedTests=false test`. Introduce the interface alone if needed to reach a behavioral red: the selected-profile control must fail because the injected factory is not used.
- [ ] Inject the factory into `databaseReadiness(DatabaseProfileProperties, DatabaseDataSourceFactory)` and use `factory.create(properties)` to supply `DatabaseReadiness`. Move the existing literal password read, guard, and `PGSimpleDataSource` setup together into the default factory implementation. Keep the factory bean under the existing profile condition.
- [ ] Run `./mvnw spotless:apply` and rerun the focused test. Then run the zero-DB assertions without networking: `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase+selectedDatabaseProfileCallsBothProbeBoundaries,SyntheticReplayTest' -Dsurefire.failIfNoSpecifiedTests=false test`. Both offline variants must complete, both counters must stay zero, and the positive control must see both calls.
- [ ] Commit the three task files by path as `Verify offline replay bypasses database initialization`.

### Task 2: Gate Compose health on TCP and document Docker

**Files:** Modify `compose.timescaledb.yaml` and `README.md`.

- [ ] With synthetic password variables set, run `docker compose -f compose.timescaledb.yaml config --format json`. Check `services.timescaledb.healthcheck.test` against `["CMD-SHELL", "pg_isready -h 127.0.0.1 -p 5432 -U postgres -d market_data"]`. The current socket-only command must fail this comparison. This check targets the regression deterministically without trying to reproduce the timing race.
- [ ] Change `healthcheck.test` to the expected command. Keep the probe inside the container on TCP port `5432` regardless of the published host port. Preserve the existing interval, timeout, and retries.
- [ ] Near the root `./mvnw -B verify` command, document that full verification uses a running Docker daemon for the pinned TimescaleDB Testcontainers tests; the targeted network-disabled P0 check needs no database container.
- [ ] Rerun the rendered configuration comparison. Then use a unique Compose project and `MARKET_DATA_DB_PORT=0` to start with a fresh named volume: `docker compose -p "$project" -f compose.timescaledb.yaml up -d --wait`. Resolve the published port with `docker compose -p "$project" -f compose.timescaledb.yaml port timescaledb 5432`. Immediately apply V001 as `market_data_migrator` over that port with the README's Flyway command or the same Flyway library from the build. Expect one executed migration. Run the packaged readiness command with the synthetic reader and writer credentials; each must emit exactly `DatabaseReady profile=timescaledb`. Clean up only the temporary project and its volume with `docker compose -p "$project" -f compose.timescaledb.yaml down --volumes`.
- [ ] Run `./mvnw -B verify` and the README's packaged P1 replay with `--network none`. Expect the reactor to pass with no failures or skips and P1 to emit 390 snapshots and `ReplayCompleted orders=0`, with a nonempty `manifest.json`.
- [ ] Commit `compose.timescaledb.yaml` and `README.md` by path as `Wait for TimescaleDB TCP readiness in Compose`.
