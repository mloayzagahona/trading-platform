# MELG Trading Platform

P0 is a Java 25, backtest-only foundation. To build the six Maven modules and run the verification suite:

```sh
./mvnw -B verify
```

`verify` checks Java formatting with Spotless. Run `./mvnw spotless:apply` to apply Google Java Format. Error Prone runs during main and test compilation.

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
