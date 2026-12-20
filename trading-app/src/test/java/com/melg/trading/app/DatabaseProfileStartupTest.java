package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.ScheduleQuery;
import com.melg.trading.core.marketdata.RawPage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.support.GenericApplicationContext;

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
  @ResourceLock(Resources.SYSTEM_OUT)
  void offlineReplayDoesNotCreateOrConnectToDatabase(boolean csv) {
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
    var probe = new DatabaseProbe();
    var provider = new ProviderProbe();
    var output = new ByteArrayOutputStream();
    PrintStream original = System.out;
    try (var captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
      System.setOut(captured);
      try (var ignored = applicationWith(probe, provider).run(arguments)) {
        // Spring Boot runs the fixture before returning the context.
      } finally {
        System.setOut(original);
      }
    }
    String replay = output.toString(StandardCharsets.UTF_8);
    assertEquals(1, replay.lines().filter(line -> line.startsWith("Snapshot watermark=")).count());
    assertTrue(replay.lines().anyMatch("ReplayCompleted orders=0"::equals), replay);
    assertEquals(csv, Files.isRegularFile(logs.resolve("manifest.json")));
    assertEquals(0, probe.creations);
    assertEquals(0, probe.connections);
    assertEquals(0, provider.calls);
  }

  @Test
  void selectedDatabaseProfileCallsBothProbeBoundaries() {
    var probe = new DatabaseProbe();
    RuntimeException failure =
        assertThrows(
            RuntimeException.class,
            () ->
                applicationWith(probe)
                    .run(
                        PROFILE,
                        "--trading.database.host=127.0.0.1",
                        "--trading.database.port=5432",
                        "--trading.database.name=market_data",
                        "--trading.database.role=market_data_reader"));
    assertEquals(1, probe.creations);
    assertEquals(1, probe.connections);
    assertTrue(failure.getMessage().contains("DB_UNREACHABLE"), failure::toString);
  }

  private static SpringApplication applicationWith(DatabaseProbe probe) {
    return applicationWith(probe, null);
  }

  private static SpringApplication applicationWith(DatabaseProbe probe, ProviderProbe provider) {
    var application = TradingApplication.application();
    application.addInitializers((GenericApplicationContext context) -> {
      context.registerBean(
          "databaseProbe",
          DatabaseDataSourceFactory.class,
          () -> probe,
          definition -> definition.setPrimary(true));
      if (provider != null) {
        context.registerBean(
            "providerProbe",
            HistoricalMarketDataProvider.class,
            () -> provider,
            definition -> definition.setPrimary(true));
      }
    });
    return application;
  }

  private static final class ProviderProbe implements HistoricalMarketDataProvider {
    private int calls;

    @Override
    public RawPage discover(DiscoveryQuery query) {
      calls++;
      throw new AssertionError("offline replay must not discover provider data");
    }

    @Override
    public RawPage schedules(ScheduleQuery query) {
      calls++;
      throw new AssertionError("offline replay must not fetch provider schedules");
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      calls++;
      throw new AssertionError("offline replay must not fetch provider pages");
    }
  }

  private static final class DatabaseProbe implements DatabaseDataSourceFactory {
    private int creations;
    private int connections;

    @Override
    public DataSource create(DatabaseProfileProperties properties) {
      creations++;
      return new PGSimpleDataSource() {
        @Override
        public Connection getConnection() throws SQLException {
          return getConnection(null, null);
        }

        @Override
        public Connection getConnection(String user, String password) throws SQLException {
          connections++;
          throw new SQLException("synthetic connection probe");
        }
      };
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
