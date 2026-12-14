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

The P0 in-memory source is test-only. CI builds the image and runs it without network access to verify that startup exits with code `1` and a specific diagnostic for a missing source or an unsupported mode. A successful replay from a mounted CSV is a P1 acceptance check.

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

The CLI displays New York time with its UTC offset (`-05:00` in winter, `-04:00` in summer). Replay events retain their UTC timestamps.
