# MELG Trading Platform

P0 is a Java 25, backtest-only foundation. To build the six Maven modules and run the verification suite:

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

The `timescaledb` profile is a readiness command for the synthetic-only market-data POC. It verifies the local service, schema (migrations V001 and V002), and selected operational role before reporting `DatabaseReady profile=timescaledb`. It does not start replay or ingestion.

Supply the four `MARKET_DATA_DB_{ADMIN,MIGRATOR,READER,WRITER}_PASSWORD` environment variables through your local secret mechanism. Keep them out of shell history and project configuration. Start the pinned service on loopback; the bootstrap SQL initializes roles on an empty local volume. Set `MARKET_DATA_DB_PORT` to override the host port.

```sh
docker compose -f compose.timescaledb.yaml up -d --wait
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
