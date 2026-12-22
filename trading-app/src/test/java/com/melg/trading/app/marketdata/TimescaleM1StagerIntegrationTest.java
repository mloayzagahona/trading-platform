package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class TimescaleM1StagerIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(120);
  private static final String ROOT = "ES";
  private static final String VENUE = "CME";
  private static final String TICKER = "ESZ6";
  private static final String CONTRACT = "ES|CME|ESZ6";

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path root;
  private static TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE_SERVICE.start();
    execute(
        """
        CREATE EXTENSION IF NOT EXISTS timescaledb;
        CREATE ROLE market_data_migrator LOGIN CREATEROLE PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_writer LOGIN PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_reader LOGIN PASSWORD 'synthetic-database-test';
        GRANT market_data_reader TO market_data_migrator WITH ADMIN TRUE, INHERIT FALSE, SET FALSE;
        GRANT pg_signal_backend TO market_data_migrator;
        CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
        GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
        """);
    migration().load().migrate();
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  @AfterAll
  static void stop() {
    DATABASE_SERVICE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  @Test
  void stagesD3WrittenArtifactsWithPerPlanStagerMetadata() throws Exception {
    DatasetId first = new DatasetId("aaaa0000-0000-0000-0000-000000000021");
    DatasetId second = new DatasetId("aaaa0000-0000-0000-0000-000000000022");
    var clock = Clock.fixed(START, ZoneOffset.UTC);
    var gate =
        new EntitlementGate(
            scope ->
                scope.datasetId().equals(scope.inputReference()) ? Origin.LICENSED : Origin.UNKNOWN,
            (scope, now) ->
                Optional.of(
                    new EntitlementEvidence(
                        "synthetic-writer-test",
                        "acct",
                        "massive",
                        Set.of(Operation.STORE),
                        Set.of(first.value(), second.value()),
                        null,
                        START,
                        START.plusSeconds(1),
                        true)));
    var writer = writerSource();
    var runner =
        new AcquisitionRunner(
            (DataAccessGate) (scope, at) -> {},
            new SyntheticProvider(),
            new RawPageArchive(root),
            new AcquisitionCheckpoint(root),
            metadata ->
                new TimescaleM1Stager(
                    metadata, writer, gate, new DatabaseReadiness(writer, WRITER), clock),
            root,
            START.plus(Duration.ofHours(1)),
            clock);

    CollectionOutcome firstResult = runner.collect(plan("plan-int-1", START, END), first);
    CollectionOutcome secondResult =
        runner.collect(plan("plan-int-2", START.plusSeconds(60), END.plusSeconds(60)), second);

    assertEquals(
        AcquisitionLifecycle.STAGED, firstResult.state(), () -> String.valueOf(firstResult));
    assertEquals(
        AcquisitionLifecycle.STAGED, secondResult.state(), () -> String.valueOf(secondResult));
    StagingResult staged = firstResult.staging();
    assertEquals(StagingResult.Status.STAGED, staged.status());
    assertEquals(firstResult.canonicalDigest(), staged.staged().digest());
    assertEquals(2, staged.staged().coverage().observedMinutes());
    assertEquals(0, staged.staged().coverage().unknownMinutes());
    try (Connection connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement();
        var rows = statement.executeQuery("SELECT count(*) FROM market_data.dataset_current")) {
      rows.next();
      assertEquals(0, rows.getInt(1));
    }
  }

  private static AcquisitionPlan plan(String id, Instant start, Instant end) {
    LocalDate tradingDate = start.atOffset(ZoneOffset.UTC).toLocalDate();
    var candidate =
        new ContractCandidate(
            ROOT,
            VENUE,
            CONTRACT,
            TICKER,
            LocalDate.parse("2026-12-31"),
            new BigDecimal("0.25"),
            List.of(tradingDate));
    var interval = new PlannedRange(start, end);
    return new AcquisitionPlan(
        id,
        start.plus(Duration.ofHours(2)),
        start,
        end,
        Duration.ZERO,
        interval,
        interval,
        List.of(candidate),
        "2026.12",
        "a".repeat(64),
        30,
        "fp-" + id,
        "massive",
        "acct",
        List.of(new OpenSession(tradingDate, interval)),
        5,
        "rights-ref-1");
  }

  private static DataSource writerSource() {
    var source = new PGSimpleDataSource();
    source.setUrl(DATABASE_SERVICE.getJdbcUrl());
    source.setUser(WRITER);
    source.setPassword(PASSWORD);
    return source;
  }

  private static void execute(String sql) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement()) {
      for (String item : sql.split(";")) {
        if (!item.isBlank()) statement.execute(item);
      }
    }
  }

  private static final class SyntheticProvider implements HistoricalMarketDataProvider {
    @Override
    public RawPage discover(DiscoveryQuery query) {
      throw new AssertionError();
    }

    @Override
    public RawPage schedules(ScheduleQuery query) {
      throw new AssertionError();
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      String rows =
          IntStream.range(0, Math.toIntExact(minutes))
              .mapToObj(i -> {
                Instant minute = query.start().plusSeconds(i * 60L);
                return """
                {"t":%d,"o":"100.00","h":"100.25","l":"99.75","c":"100.00","v":10,"dv":"1000","n":2,"bc":1}
                """
                    .formatted(minute.getEpochSecond() * 1_000_000_000L);
              })
              .collect(Collectors.joining(","));
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), rows);
      return new RawPage(
          RawPage.Status.OK,
          body.getBytes(StandardCharsets.UTF_8),
          query.requestIdentity(),
          query.ticker(),
          query.start(),
          query.end(),
          null);
    }
  }
}
