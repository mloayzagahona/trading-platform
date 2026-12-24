# MELG Trading Platform

## Concise description

MELG Trading Platform is a local, Java 25, `BACKTEST`-only trading platform for deterministic market-data validation, causal analysis, strategy evaluation, simulated execution, and reproducible reporting. It runs six Maven modules, uses synthetic fixtures for automated checks, and never connects to a broker or places live orders.

## What it does and how

The platform is built as a dependency-inverted pipeline. `trading-core` defines the immutable domain records, enums, and ports; the other modules implement those contracts and compose them in `trading-app`. There is no Spring or transport dependency in the core: `trading-core` stays JDK-only, `trading-market-data` owns market-data preparation and acquisition, `trading-analysis` and `trading-strategies` own the analytical and strategy layers, `trading-backtesting` owns simulated execution and reporting, and `trading-app` is the Spring Boot composition and CLI layer.

A run starts from either committed synthetic CSV/YAML fixtures or an acquisition plan. The offline path reads strict CSV bars, instrument metadata, and dated exchange calendars; validates ticks, OHLC ordering, sessions, and timestamps; aggregates session-aware bars; and publishes snapshots in UTC order. The analysis layer resolves provider capabilities into a dependency plan, executes providers synchronously per snapshot, and validates watermark/availability causality. The strategy layer creates fresh profile instances per run, evaluates enabled TTFM and JadeCap profiles, and arbitrates intents with deterministic priorities. The backtesting layer advances execution, risk, ledger, and reporting phases per snapshot, producing canonical JSON/CSV artifacts and a provenance manifest. The TimescaleDB path adds readiness checks, D2/D3 staging artifacts, D4 dated-bucket mapping with independent Java/SQL parity, causal roll and strict-eligibility derivation, atomic evidence-backed publication with recovery, and published-only pinned snapshot reads. It remains local and explicit through the `timescaledb` profile, which composes D4 adapters by reader/writer role through a fail-closed `SnapshotComposition` boundary.

Every input and output is deterministic: UTC instants drive event ordering, exact decimals replace floating point, file writes use temporary siblings plus atomic moves where durability matters, and configuration is validated before any source is opened. Full verification covers formatting, compilation with Error Prone, unit/integration tests, architecture rules, and aggregate JaCoCo coverage.

## Module map

| Module | Responsibility | README |
| --- | --- | --- |
| `trading-core` | JDK-only domain records, value objects, and SPIs | [trading-core/README.md](trading-core/README.md) |
| `trading-market-data` | CSV/YAML loading, calendars, aggregation, provenance, D4 mapping/reduction/roll/lineage, canonical M1 datasets, and D3 acquisition | [trading-market-data/README.md](trading-market-data/README.md) |
| `trading-analysis` | Capability registry and TTFM/JadeCap analysis providers | [trading-analysis/README.md](trading-analysis/README.md) |
| `trading-strategies` | Strategy engine, TTFM/JadeCap profiles, and same-watermark arbitration | [trading-strategies/README.md](trading-strategies/README.md) |
| `trading-backtesting` | Replay loop, risk, simulated execution, ledger, metrics, and reporting | [trading-backtesting/README.md](trading-backtesting/README.md) |
| `trading-app` | Spring Boot CLI, configuration, role-scoped D4 composition, snapshot publication and published-only reads, TimescaleDB readiness, and market-data adapters | [trading-app/README.md](trading-app/README.md) |

## Activities

```mermaid
flowchart TD
    Input["Synthetic CSV/YAML fixtures<br/>or D3 acquisition artifact"] --> MD["trading-market-data<br/>parse, validate, aggregate, canonicalize"]
    MD --> CORE["trading-core contracts<br/>immutable records and SPIs"]
    CORE --> APP["trading-app<br/>composition and CLI"]
    APP --> Replay["ReplayCoordinator<br/>UTC-ordered snapshots"]
    Replay --> Analysis["trading-analysis<br/>provider registry + causal results"]
    Analysis --> Strategies["trading-strategies<br/>TTFM/JadeCap + arbitration"]
    Strategies --> Backtesting["trading-backtesting<br/>risk, simulated execution, ledger"]
    Backtesting --> Reports["Reports and manifests<br/>JSON, CSV, SHA-256 provenance"]
    APP --> DB{"profile=timescaledb"}
    DB -- "yes" --> Ready["DatabaseReadiness<br/>V001–V008 + role grants"]
    DB -- "no" --> Replay
    MD --> Stager["DatasetStager<br/>TimescaleM1Stager"]
    Stager --> Ready
    Ready --> Role{"database.role?"}
    Role -- "writer" --> Publish["D4 preparation + publication<br/>mapping, parity, roll, evidence, pointer"]
    Role -- "reader" --> Read["D4 published-only reads<br/>pinned snapshot handles"]
```

## Build and verification

New here? [development.md](development.md) walks through the setup, your first replay, and the database path.

To build the six Maven modules and run the verification suite:

```sh
./mvnw -B verify
```

`verify` checks Java formatting with Spotless. Run `./mvnw spotless:apply` to apply Google Java Format. Error Prone runs during main and test compilation.

Full verification requires a running Docker daemon for the pinned TimescaleDB Testcontainers tests. The targeted [offline synthetic replay](#offline-synthetic-replay) check needs no database container.

`verify` also requires at least 80% overall Java line coverage. JaCoCo writes the [HTML report](trading-app/target/site/jacoco-aggregate/index.html) and XML report under `trading-app/target/site/jacoco-aggregate/`.

## Packaging and dependencies

The Spring Boot Maven plugin creates the executable app JAR in `trading-app/target/`. Build it and use it as the input to the layered Docker image:

```sh
./mvnw -B -pl trading-app -am clean package
docker build -t melg-trading-platform:p0 .
```

The P0 in-memory source is test-only. CI builds the image and runs it without network access to verify that startup exits with code `1` and a specific diagnostic for a missing source or an unsupported mode. CI also replays the committed synthetic fixture from a read-only mount with networking disabled, asserting exit `0`, the expected snapshots, the provenance manifest, and zero orders.

`verify` generates a CycloneDX runtime SBOM at `trading-app/target/bom.json`. CI uploads it as `trading-app-sbom`. Dependabot checks Maven dependencies and Docker base images weekly. Use `./mvnw -B -pl trading-app -am dependency:tree` after building to inspect the resolved graph. Maven Enforcer rejects snapshot dependencies in release-versioned builds. Keep repository credentials in Maven user settings or CI secrets.

## Runtime configuration

`TRADING_MODE` defaults to `BACKTEST`. The CLI validates it before market-data source initialization. Set `SPRING_PROFILES_ACTIVE=json-logs` to emit structured JSON framework logs; the replay output keeps its existing format.

The P0 runs on one synchronous replay loop. [Spring Boot 4.2 virtual threads](https://docs.spring.io/spring-boot/4.2/reference/features/task-execution-and-scheduling.html) are opt-in and are unnecessary for this workload. HTTP management endpoints and tracing are deferred until there is a service to observe.

## Offline synthetic replay

After the build has resolved dependencies, run the smoke test on Linux with `unshare` from util-linux and user namespaces enabled:

```sh
unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am \
  -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test
```

The test starts the Spring Boot CLI twice in fresh JVMs, feeds it one closed `MNQ-SYNTHETIC` one-minute bar, and checks for one close followed by successful completion with zero orders on both runs. The in-memory source is test-only. No market-data download, broker, database, or sidecar is needed.

## Local TimescaleDB readiness

The `timescaledb` profile is a readiness command for the synthetic-only market-data POC. It verifies the local service, schema (migrations V001 through V008), controlled-interface function security, and the selected operational role's narrowed grants before reporting `DatabaseReady profile=timescaledb`. It does not start replay or ingestion.

Under the same profile, Spring exposes only the D4 services for the selected role: the reader composes `TimescaleSnapshotRepository`, while the writer composes aggregate preparation, roll preparation, and `TimescaleSnapshotPublisher`. Trusted dataset/profile scopes, acquisition plans, rights, lineage root, and clock enter through `SnapshotComposition`; absent host inputs fail closed. The readiness CLI output remains unchanged.

Mixed-era generations fail closed: a generation staged before the documented-halt coverage alignment cannot be published by post-alignment code — the stored evidence and digests are never rewritten in place, and corrections generate a new dataset ID (SPEC-M1-PUB-001).

Supply the four `MARKET_DATA_DB_{ADMIN,MIGRATOR,READER,WRITER}_PASSWORD` environment variables through your local secret mechanism. Keep them out of shell history and project configuration. Start the pinned service on loopback; the bootstrap SQL initializes roles when the data directory is empty. Set `MARKET_DATA_DB_PORT` to override the host port.

The durable operator workflow is documented in the [TP-M1 local TimescaleDB runbook](docs/plans/2026-12-21-tp-m1-local-db-runbook.md). `scripts/market-data/local_db_readiness.py` reads an owner-only env file, starts and checks the pinned service, applies the packaged Flyway 12.11.0 migrations without a separate Flyway CLI, and verifies both roles:

```sh
python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env
```

### Containerized stack (app plus TimescaleDB)

All database files persist as host files under `data/timescaledb` (bind mount; override with the `MARKET_DATA_DB_DATA_DIR` environment variable). `scripts/market-data/deploy_local_stack.py` packages the app jar on the host, builds the image, starts the pinned database, applies the packaged migrations, and runs the app container as a one-shot readiness job:

```sh
python3 scripts/market-data/deploy_local_stack.py --env-file /tmp/opencode/tp-m1-db.env
```

The app container shares the database's network namespace because the `timescaledb` profile only accepts loopback hosts. The job prints `DatabaseReady profile=timescaledb` and exits; it is not a resident service. To reset the disposable local dataset, stop the stack and remove `data/timescaledb` (the directory is owned by the container's postgres account with mode `0700`; use `sudo` if your account cannot remove it); bootstrap and migrations rerun on the next start.

Manual commands remain available:

```sh
docker compose --env-file /tmp/opencode/tp-m1-db.env -f compose.timescaledb.yaml up -d --wait
```

With Flyway CLI `12.11.0` and PostgreSQL support installed, apply the packaged migration separately as the migration role:

```sh
FLYWAY_URL="jdbc:postgresql://127.0.0.1:${MARKET_DATA_DB_PORT:-5432}/market_data" \
FLYWAY_USER=market_data_migrator \
FLYWAY_PASSWORD="$MARKET_DATA_DB_MIGRATOR_PASSWORD" \
flyway -defaultSchema=market_data -createSchemas=false \
  -locations=filesystem:trading-app/src/main/resources/db/marketdata migrate
```

After building with `./mvnw -B package`, run the readiness command as the reader. To check the writer, use `market_data_writer` and its corresponding password.

```sh
MARKET_DATA_DB_PASSWORD="$MARKET_DATA_DB_READER_PASSWORD" \
java -Duser.timezone=UTC -jar trading-app/target/trading-app-0.1.0-SNAPSHOT.jar \
  --trading.profile=timescaledb \
  --trading.database.host=127.0.0.1 \
  --trading.database.port="${MARKET_DATA_DB_PORT:-5432}" \
  --trading.database.name=market_data \
  --trading.database.role=market_data_reader
```

Leave the profile unset or choose `offline` for the existing fixtures. The database profile rejects CSV/backtesting settings and never falls back to offline replay.

## Packaged offline fixture replay

The synthetic acceptance fixtures are committed under `data/synthetic/` (valid session, holiday closures, DST transition, truncated session, overnight trading). Licensed inputs belong in `data/licensed/`, which is excluded from version control.

To replay the valid-session fixture with the packaged CLI, read-only mount, and networking disabled:

```sh
docker build -t melg-trading-platform:p1 .
mkdir -p target/p1-results && chmod 777 target/p1-results
docker run --rm --network none \
  -v "$PWD/data/synthetic/valid-session:/fixture:ro" \
  -v "$PWD/target/p1-results:/results" \
  melg-trading-platform:p1 \
  --trading.market-data.start=2026-01-15T14:30:00Z \
  --trading.market-data.end=2026-01-15T21:00:00Z \
  --trading.market-data.csv-path=/fixture/bars.csv \
  --trading.market-data.instrument-metadata-path=/fixture/instruments.yaml \
  --trading.market-data.calendar-path=/fixture/calendar.yaml \
  --trading.market-data.contract-id=MNQ-SYNTHETIC \
  --trading.market-data.timeframes=1m \
  --trading.market-data.calendar-revision=2026-01 \
  --trading.market-data.results-directory=/results
```

The run exits `0`, prints one snapshot line per closed minute bar, and writes `manifest.json` — the SHA-256 identities of the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version — into the results directory. A failed run writes neither a manifest nor partial artifacts.

The CLI displays New York time with its UTC offset (`-05:00` in winter, `-04:00` in summer). Replay events retain their UTC timestamps.

## Offline P4 synthetic replay

P4 adds the `MNQ-P4-SYNTHETIC-v1` fixture under `data/synthetic/p4-replay/` and runs the full backtesting pipeline when `trading.backtesting` is configured. The run writes a unique `run-NNNN` directory under the results parent containing `run-manifest.json`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `events.jsonl`, and `backtest-results.json` with a canonical hash; it does not write the legacy `manifest.json`.

To build and replay it offline with read-only fixture mount:

```sh
docker build -t melg-trading-platform:p4 .
mkdir -p target/p4-results && chmod 777 target/p4-results
docker run --rm --network none \
  -v "$PWD/data/synthetic/p4-replay:/fixture:ro" \
  -v "$PWD/target/p4-results:/results" \
  melg-trading-platform:p4 \
  --trading.market-data.start=2026-02-01T23:00:00Z \
  --trading.market-data.end=2026-03-09T14:02:00Z \
  --trading.market-data.csv-path=/fixture/bars.csv \
  --trading.market-data.instrument-metadata-path=/fixture/instruments.yaml \
  --trading.market-data.calendar-path=/fixture/calendar.yaml \
  --trading.market-data.contract-id=MNQ-SYNTHETIC \
  --trading.market-data.timeframes=1m,15m,1h,4h,1d \
  --trading.market-data.calendar-revision=MNQ-P4-SYNTHETIC-v1 \
  --trading.market-data.results-directory=/results \
  --trading.strategies.enabled-profile-ids=TTFM_2027_POC_FIXED_H4_M15 \
  --trading.backtesting.initial-capital=10000.00 \
  --trading.backtesting.quantity=1 \
  --trading.backtesting.max-positions-per-instrument=1 \
  --trading.backtesting.max-pending-entries-per-instrument=1 \
  --trading.backtesting.fee-per-contract-per-side=0.40 \
  --trading.backtesting.slippage-ticks-per-market-or-stop-fill=1 \
  --trading.backtesting.spread-ticks=1 \
  --trading.backtesting.price-reference=TRADE_PRICE_PROXY \
  --trading.backtesting.ambiguous-exit-policy=STOP_FIRST \
  --trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH \
  --trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG \
  --trading.backtesting.conflict-policy=REJECT_OPPOSING
```

The CLI exits `0`, reports `ReplayCompleted orders=4` and `RunDirectory=/results/run-0001`, and the closed trade has net P&L `-4.30`, planned risk `6.30`, and final equity `9995.70`. Repeating the run in another results parent produces the same `canonicalHash` and identical `backtest-results.json`. A failed P4 run exits nonzero and leaves only a `FAILED` `run-manifest.json` in an allocated run directory. Legacy runs without `trading.backtesting` keep the `manifest.json` behavior above.

`--trading.backtesting.evaluation-start` (optional) sets the warmup boundary: bars before this instant replay without producing entries, ledger contributions, or reporting artifacts, while causal state is preserved across the boundary. The value must be an offset-bearing ISO-8601 instant aligned to a whole UTC minute (for example `2026-11-01T00:00:00-04:00`); absent means no warmup boundary and the full range evaluates.

## JadeCap profile

JadeCap is disabled by default. To enable it in a backtest, include `JADECAP_POC_H1_M5` in `--trading.strategies.enabled-profile-ids` and include `1h` and `5m` in `--trading.market-data.timeframes`. H1 supplies the setup, the M5 grid supplies the session cutoff, and M1 bars are replayed automatically. Keep TTFM's other timeframes when running both profiles. The fixed priorities are TTFM `50` and JadeCap `60`, with the lower value winning same-direction conflicts. Set `--trading.strategies.jadecap.location-lookback=<1–120>` to override the default of 12 completed H1 bars.

Run the JadeCap-only known-answer, invalidation, and session-cutoff fixtures without network access after Maven has resolved the dependencies:

```sh
unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am \
  -Dtest=P5JadeCapReplayTest -Dsurefire.failIfNoSpecifiedTests=false test
```

The suite generates its synthetic bars and calendars in temporary directories. To see JadeCap and TTFM compete in the packaged P4 fixture above, add `5m` to that command's timeframes and set `--trading.strategies.enabled-profile-ids=TTFM_2027_POC_FIXED_H4_M15,JADECAP_POC_H1_M5`. JadeCap loses the same-direction conflict to TTFM at 10:00 EDT.

The [P5 specification](specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md) defines the EQ limit, gross 3R target, session rules, and synthetic acceptance cases.

## P6 evaluation

The [P6 evaluation guide](docs/p6-evaluation.md) documents fixture export, identity capture, network-disabled reproduction, strict-configuration probes, coverage extraction, and the peak-RSS baseline. P6 evaluation uses synthetic data and produces an engineering `GO` or `NO-GO` recommendation, not authorization for historical, paper, or live trading.
