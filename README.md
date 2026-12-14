# MELG Trading Platform

P0 is a Java 25, backtest-only foundation. To build the six Maven modules and run the verification suite:

```sh
./mvnw -B verify
```

`verify` checks Java formatting with Spotless. Run `./mvnw spotless:apply` to apply Google Java Format. Error Prone runs during main and test compilation.

`verify` also requires at least 80% overall Java line coverage. JaCoCo writes the [HTML report](trading-app/target/site/jacoco-aggregate/index.html) and XML report under `trading-app/target/site/jacoco-aggregate/`.

## Offline synthetic replay

After the build has resolved dependencies, run the smoke test on Linux with `unshare` from util-linux and user namespaces enabled:

```sh
unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am \
  -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test
```

The test starts the Spring Boot CLI twice in fresh JVMs, feeds it one closed `MNQ-SYNTHETIC` one-minute bar, and checks for one close followed by successful completion with zero orders on both runs. The in-memory source is test-only. No market-data download, broker, database, or sidecar is needed.

The CLI displays New York time with its UTC offset (`-05:00` in winter, `-04:00` in summer). Replay events retain their UTC timestamps.
