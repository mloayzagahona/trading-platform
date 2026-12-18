package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DatabaseProfileStartupTest {
  private static final String PROFILE = "--trading.profile=timescaledb";
  private static final String FIXTURE =
      "--spring.main.sources=" + SyntheticBarFixture.class.getName();

  @TempDir Path logs;

  @ParameterizedTest
  @ValueSource(strings = {"localhost", "127.0.0.1,example.invalid", "jdbc:postgresql://127.0.0.1"})
  void nonlocalEndpointNeverConnects(String host) throws Exception {
    try (var listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      var connected = new AtomicBoolean();
      Thread probe =
          Thread.ofVirtual()
              .start(() -> {
                try (var ignored = listener.accept()) {
                  connected.set(true);
                } catch (java.io.IOException ignored) {
                  // Closing the listener releases the probe if there was no connection.
                }
              });
      try {
        CliProcess cli = startDatabase(host, listener.getLocalPort());
        assertRejected(cli, "DB_ENDPOINT_NOT_LOCAL");
      } finally {
        listener.close();
        probe.join();
      }
      assertFalse(connected.get());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void offlineStartupDoesNotCreateDatasource(boolean csv) {
    var fixture = Path.of("..", "data", "synthetic", "valid-session");
    String[] arguments =
        csv
            ? new String[] {
              "--trading.market-data.start=2026-01-15T14:30:00Z",
              "--trading.market-data.end=2026-01-15T14:31:00Z",
              "--trading.market-data.csv-path=" + fixture.resolve("bars.csv"),
              "--trading.market-data.instrument-metadata-path="
                  + fixture.resolve("instruments.yaml"),
              "--trading.market-data.calendar-path=" + fixture.resolve("calendar.yaml"),
              "--trading.market-data.contract-id=MNQ-SYNTHETIC",
              "--trading.market-data.timeframes=1m",
              "--trading.market-data.calendar-revision=2026-01",
              "--trading.market-data.results-directory=" + logs
            }
            : new String[] {FIXTURE};
    try (var context = TradingApplication.application().run(arguments)) {
      assertEquals(0, context.getBeanNamesForType(DataSource.class).length);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"LIVE", "PAPER", "UNKNOWN"})
  void unsupportedModeNeverOpensAnySource(String mode) throws Exception {
    CliProcess cli = CliProcess.run(logs, FIXTURE, PROFILE, "--trading.mode=" + mode);
    assertRejected(cli, "Unsupported trading mode");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "--trading.profile=unexpected",
        "--trading.market-data.csv-path=must-not-be-opened.csv",
        "--trading.backtesting.initial-equity=1"
      })
  void invalidOrMixedProfileConfigurationStopsBeforeSourceOpen(String option) throws Exception {
    CliProcess cli =
        option.startsWith("--trading.profile")
            ? CliProcess.run(logs, FIXTURE, option)
            : CliProcess.run(logs, FIXTURE, PROFILE, option);
    assertRejected(cli, "trading.profile");
    assertFalse(cli.output().contains("must-not-be-opened.csv"), cli.output());
  }

  @Test
  void selectedDbProfileUnreachableFailsWithoutFallback() throws Exception {
    unavailableEndpointRejectsWithoutEcho("secret-sentinel");
  }

  @Test
  void placeholderShapedPasswordNeverReachesStartupOutput() throws Exception {
    unavailableEndpointRejectsWithoutEcho("secret-sentinel-${unresolved.synthetic.d1.password}");
  }

  private void unavailableEndpointRejectsWithoutEcho(String password) throws Exception {
    int port;
    try (var listener = new ServerSocket(0)) {
      port = listener.getLocalPort();
    }
    CliProcess cli = startDatabase("127.0.0.1", port, password);
    assertFalse(cli.output().contains("secret-sentinel"), "startup exposed credential content");
    assertRejected(cli, "DB_UNREACHABLE");
    assertFalse(cli.output().contains("jdbc:postgresql"), cli.output());
  }

  private CliProcess startDatabase(String host, int port) throws Exception {
    return startDatabase(host, port, "secret-sentinel");
  }

  private CliProcess startDatabase(String host, int port, String password) throws Exception {
    return CliProcess.run(
        logs,
        Map.of("MARKET_DATA_DB_PASSWORD", password),
        FIXTURE,
        PROFILE,
        "--trading.database.host=" + host,
        "--trading.database.port=" + port,
        "--trading.database.name=market_data",
        "--trading.database.role=market_data_reader");
  }

  private static void assertRejected(CliProcess cli, String category) {
    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains(category), cli.output());
    assertFalse(cli.output().contains("DatabaseReady"), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
    assertFalse(cli.output().contains("Snapshot watermark"), cli.output());
  }
}
