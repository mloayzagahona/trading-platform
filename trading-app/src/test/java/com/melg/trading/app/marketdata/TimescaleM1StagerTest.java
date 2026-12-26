package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.core.marketdata.StagingResult.Status;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.OriginRevocationGate;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

@Tag("db")
class TimescaleM1StagerTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String READER = "market_data_reader";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = Instant.parse("2026-12-18T14:33:00Z");
  private static final String ROOT = "ES";
  private static final String VENUE = "CME";
  private static final String TICKER = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String GENERATION_A = "gen-1";
  private static final String GENERATION_B = "gen-2";
  private static final String ID_1 = "aaaa0000-0000-0000-0000-000000000001";
  private static final String ID_2 = "aaaa0000-0000-0000-0000-000000000002";
  private static final String ID_3 = "aaaa0000-0000-0000-0000-000000000003";
  private static final String ID_4 = "aaaa0000-0000-0000-0000-000000000004";
  private static final String ID_5 = "aaaa0000-0000-0000-0000-000000000005";
  private static final String ID_6 = "aaaa0000-0000-0000-0000-000000000006";
  private static final String ID_7 = "aaaa0000-0000-0000-0000-000000000007";
  private static final String ID_8 = "aaaa0000-0000-0000-0000-000000000008";
  private static final String ID_9 = "aaaa0000-0000-0000-0000-000000000009";
  private static final String ID_PUB = "aaaa0000-0000-0000-0000-000000000010";
  private static final String ID_ZERO_ROW = "aaaa0000-0000-0000-0000-000000000011";
  private static final String ID_INGRESS = "aaaa0000-0000-0000-0000-000000000012";
  private static final String ID_REVOKED = "aaaa0000-0000-0000-0000-000000000013";
  private static final String MIGRATOR = "market_data_migrator";
  private static final CoverageAssessment EXPECTED_COVERAGE =
      new CoverageAssessment(3, 2, 0, 1, 0, 0L);

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path base;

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

  /* ---------------- fixtures -------------------- */

  private static MarketDataMetadata metadata() {
    return new MarketDataMetadata(
        "synthetic-source",
        List.of(
            new MarketDataMetadata.ContractTick(
                ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, START, END)),
        new MarketDataMetadata.ScheduleVersion("2026.12", START, END),
        List.of(
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                Instant.parse("2026-12-18T14:32:00Z"),
                MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                "session close")),
        Map.of("rawEvidence", "sha256-of-raw-fixture"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MarketDataMetadata zeroRowMetadata() {
    return new MarketDataMetadata(
        "synthetic-source",
        List.of(
            new MarketDataMetadata.ContractTick(
                ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, START, END)),
        new MarketDataMetadata.ScheduleVersion("2026.12", START, END),
        List.of(
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                START,
                MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                "session close"),
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                START.plusSeconds(60),
                MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE,
                "proven no trade"),
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                START.plusSeconds(120),
                MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                "session close")),
        Map.of("rawEvidence", "sha256-of-raw-fixture"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MinuteBar bar(
      Instant start,
      BigDecimal open,
      BigDecimal high,
      BigDecimal low,
      BigDecimal close,
      long volume,
      BigDecimal dollarVolume,
      Long tradeCount,
      String source) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        open,
        high,
        low,
        close,
        volume,
        dollarVolume,
        tradeCount,
        2,
        3,
        2,
        0,
        Quality.COMPLETE,
        source);
  }

  private static List<MinuteBar> bars() {
    return List.of(
        bar(
            START,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            Long.MAX_VALUE,
            null,
            null,
            "massive-url"),
        bar(
            START.plusSeconds(60),
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            200,
            BigDecimal.ZERO,
            0L,
            "synthetic-fixture"));
  }

  private static List<MinuteBar> barsWith(BigDecimal open) {
    List<MinuteBar> bars = bars();
    MinuteBar[] rebuilt = new MinuteBar[bars.size()];
    for (int i = 0; i < bars.size(); i++) {
      MinuteBar bar = bars.get(i);
      rebuilt[i] =
          new MinuteBar(
              bar.contractId(),
              bar.timeframe(),
              bar.barStart(),
              bar.barEnd(),
              open,
              open.add(new BigDecimal("0.50")),
              open.subtract(new BigDecimal("0.25")),
              open.add(new BigDecimal("0.25")),
              bar.volume(),
              bar.dollarVolume(),
              bar.tradeCount(),
              bar.sourceBarCount(),
              bar.expectedTradingMinutes(),
              bar.observedMinutes(),
              bar.verifiedNoTradeMinutes(),
              bar.quality(),
              bar.source());
    }
    return List.of(rebuilt);
  }

  private String writeArtifact(Path target, List<MinuteBar> bars) {
    String digest = CanonicalM1.write(target, bars.stream(), metadata());
    return digest;
  }

  private TimescaleM1Stager stager() {
    return new TimescaleM1Stager(
        metadata(), writerSource(), syntheticGate(), new DatabaseReadiness(writerSource(), WRITER));
  }

  private TimescaleM1Stager stagerWith(Runnable beforeCopy, Runnable afterLocked) {
    return new TimescaleM1Stager(
        metadata(),
        writerSource(),
        syntheticGate(),
        new DatabaseReadiness(writerSource(), WRITER),
        beforeCopy,
        afterLocked);
  }

  private static OriginRevocationGate syntheticGate() {
    return new OriginRevocationGate(scope -> Origin.SYNTHETIC, RevocationGate.NONE);
  }

  private static DataSource writerSource() {
    var source = new PGSimpleDataSource();
    source.setServerNames(new String[] {"127.0.0.1"});
    source.setPortNumbers(new int[] {DATABASE_SERVICE.getMappedPort(5432)});
    source.setDatabaseName(DATABASE);
    source.setUser(WRITER);
    source.setPassword(PASSWORD);
    source.setConnectTimeout(3);
    source.setSocketTimeout(60);
    return source;
  }

  private static Connection connectAs(String role) throws SQLException {
    return DriverManager.getConnection(DATABASE_SERVICE.getJdbcUrl(), role, PASSWORD);
  }

  private static void execute(String sql) throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private static void executeAsMigrator(String sql) throws SQLException {
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private static long queryLong(String sql) throws SQLException {
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected a row for: " + sql);
      }
      return rows.getLong(1);
    }
  }

  private long generationState(String id) throws SQLException {
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT count(*) FROM market_data.dataset_generation"
                    + " WHERE dataset_id = '"
                    + id
                    + "' AND state = 'STAGED'")) {
      rows.next();
      return rows.getLong(1);
    }
  }

  private long candleRowCount(String id) throws SQLException {
    return queryLong("SELECT count(*) FROM market_data.candle_1m WHERE dataset_id = '" + id + "'");
  }

  private long metadataRowCount(String id) throws SQLException {
    return queryLong(
        "SELECT count(*) FROM market_data.dataset_metadata WHERE dataset_id = '" + id + "'");
  }

  private long attestationRowCount(String id) throws SQLException {
    return queryLong(
        "SELECT count(*) FROM market_data.dataset_attestation WHERE dataset_id = '" + id + "'");
  }

  private long currentPointerCount(String id) throws SQLException {
    // dataset_current is invisible to the writer; read it through the migrator role.
    try (var connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT count(*) FROM market_data.dataset_current WHERE dataset_id = '"
                    + id
                    + "'")) {
      rows.next();
      return rows.getLong(1);
    }
  }

  private void expectAccessDenied(Connection connection, String sql) throws SQLException {
    try (var statement = connection.createStatement()) {
      statement.execute(sql);
      fail("expected insufficient privilege for: " + sql);
    } catch (SQLException error) {
      assertEquals("42501", error.getSQLState(), () -> "unexpected error for: " + sql);
    }
  }

  /* ---------------- tests -------------------- */

  @Test
  void copyPreservesDigestIncludingNulls() throws Exception {
    String id = ID_1;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    List<MinuteBar> bars = bars();
    String digest = writeArtifact(artifact, bars);

    TimescaleM1Stager stager = stager();
    StagingResult result = stager.stage(new DatasetId(id), artifact);

    assertEquals(Status.STAGED, result.status(), () -> String.valueOf(result));
    assertNotNull(result.staged());
    assertEquals(new DatasetId(id), result.staged().id());
    assertEquals(digest, result.staged().digest());
    assertEquals(EXPECTED_COVERAGE, result.staged().coverage());

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT contract_id, timeframe, session_date, root, venue, ticker, open, high, low,"
                    + " close, volume, dollar_volume, trade_count, source_bar_count,"
                    + " expected_trading_minutes, observed_minutes, verified_no_trade_minutes,"
                    + " quality, source"
                    + " FROM market_data.candle_1m WHERE dataset_id = '"
                    + id
                    + "'"
                    + " ORDER BY contract_id, bar_start")) {
      assertTrue(rows.next());
      assertEquals(CONTRACT, rows.getString(1));
      assertEquals("1m", rows.getString(2));
      assertEquals("2026-12-18", rows.getString(3));
      assertEquals(ROOT, rows.getString(4));
      assertEquals(VENUE, rows.getString(5));
      assertEquals(TICKER, rows.getString(6));
      assertEquals(0, new BigDecimal("1.00").compareTo(rows.getBigDecimal(7)));
      assertEquals(0, new BigDecimal("0.75").compareTo(rows.getBigDecimal(9)));
      assertEquals(Long.MAX_VALUE, rows.getLong(11));
      assertNull(rows.getBigDecimal(12));
      assertNull(rows.getObject(13), "trade_count must stay null");
      assertEquals(2, rows.getInt(14));
      assertEquals(3, rows.getInt(15));
      assertEquals(2, rows.getInt(16));
      assertEquals(0, rows.getInt(17));
      assertEquals("COMPLETE", rows.getString(18));
      assertEquals("massive-url", rows.getString(19));
      assertTrue(rows.next());
      assertEquals(0, new BigDecimal("1.00").compareTo(rows.getBigDecimal(7)));
      assertEquals(200, rows.getLong(11));
      assertEquals(0, BigDecimal.ZERO.compareTo(rows.getBigDecimal(12)));
      assertEquals(0L, rows.getLong(13));
      assertEquals("synthetic-fixture", rows.getString(19));
      assertFalse(rows.next());
    }

    assertEquals(1, generationState(id));
    assertEquals(2, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(0, currentPointerCount(id));

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT source_identity, schema_version, logical_digest, frozen_metadata"
                    + " FROM market_data.dataset_metadata WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("synthetic-source", rows.getString(1));
      assertEquals("0.1", rows.getString(2));
      assertEquals(digest, rows.getString(3));
      String frozen = rows.getString(4);
      assertTrue(frozen.contains("synthetic-source"), frozen);
      assertTrue(frozen.contains("sha256-of-raw-fixture"), frozen);
      assertTrue(frozen.contains("rights-ref-1"), frozen);
      assertTrue(frozen.contains("acct-1"), frozen);
    }

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT schema_version, logical_digest, row_count, coverage"
                    + " FROM market_data.dataset_attestation WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("0.1", rows.getString(1));
      assertEquals(digest, rows.getString(2));
      assertEquals(2, rows.getLong(3));
      String coverage = rows.getString(4);
      Map<String, Object> coverageMap = new JsonMapper().readValue(coverage, Map.class);
      assertEquals(3, ((Number) coverageMap.get("expected")).longValue());
      assertEquals(2, ((Number) coverageMap.get("observed")).longValue());
      assertEquals(0, ((Number) coverageMap.get("verifiedNoTrade")).longValue());
      assertEquals(1, ((Number) coverageMap.get("scheduledClosure")).longValue());
      assertEquals(0, ((Number) coverageMap.get("unknown")).longValue());
    }

    try (var connection = connectAs(READER)) {
      expectAccessDenied(connection, "SELECT * FROM market_data.candle_1m LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_metadata LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_attestation LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_generation LIMIT 1");
    }
  }

  @Test
  void interruptedCopyCanRetrySameId() throws Exception {
    String id = ID_2;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    String digest = writeArtifact(artifact, bars());

    TimescaleM1Stager interrupted =
        stagerWith(
            () -> {
              throw new IllegalStateException("injected mid-COPY failure");
            },
            () -> {});
    StagingResult interruptedResult = interrupted.stage(new DatasetId(id), artifact);

    assertEquals(
        Status.RETRYABLE, interruptedResult.status(), () -> String.valueOf(interruptedResult));
    assertNull(interruptedResult.staged());
    assertEquals(0, candleRowCount(id));
    assertEquals(0, metadataRowCount(id));
    assertEquals(0, attestationRowCount(id));
    assertEquals(0, generationState(id));

    TimescaleM1Stager retried = stager();
    StagingResult retryResult = retried.stage(new DatasetId(id), artifact);
    assertEquals(Status.STAGED, retryResult.status(), () -> String.valueOf(retryResult));
    assertEquals(digest, retryResult.staged().digest());
    assertEquals(2, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(1, generationState(id));
  }

  @Test
  void revocationDuringCopyRollsBackStagedRows() throws Exception {
    String id = ID_REVOKED;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());
    var coordinator =
        new RevocationCoordinator(
            Clock.systemUTC(), (scope, effectiveAt) -> {}, (scope, now) -> {});
    var authorization =
        new AccessScope(
            AccessScope.Operation.STORE,
            "governance",
            "synthetic-source",
            "synthetic-account",
            id,
            null);
    var gate = new OriginRevocationGate(scope -> Origin.SYNTHETIC, coordinator);
    var stager =
        new TimescaleM1Stager(
            metadata(),
            writerSource(),
            gate,
            new DatabaseReadiness(writerSource(), WRITER),
            () -> coordinator.suspend(authorization, Instant.EPOCH),
            () -> {});

    StagingResult result = stager.stage(new DatasetId(id), artifact);

    assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
    assertEquals("DATA_ACCESS_DENIED", result.category());
    assertEquals(0, generationState(id));
    assertEquals(0, candleRowCount(id));
  }

  @Test
  void databaseSuspensionRejectsStagingWhenJavaGateAllowsIt() throws Exception {
    String id = "aaaa0000-0000-0000-0000-000000000014";
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());
    var stager =
        stagerWith(
            () -> {},
            () -> {
              try {
                executeAsMigrator(
                    "INSERT INTO market_data.access_revocation (dataset_id, effective_at) VALUES ('"
                        + id
                        + "', clock_timestamp())");
              } catch (SQLException ex) {
                throw new AssertionError(ex);
              }
            });

    StagingResult result = stager.stage(new DatasetId(id), artifact);

    assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
    assertEquals("DATA_ACCESS_DENIED", result.category());
    assertEquals(0, generationState(id));
    assertEquals(0, candleRowCount(id));
    assertEquals(0, currentPointerCount(id));
  }

  @Test
  void wrongDigestQuarantinesStage() throws Exception {
    String id = ID_3;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());

    TimescaleM1Stager stager = stager();
    StagingResult staged = stager.stage(new DatasetId(id), artifact);
    assertEquals(Status.STAGED, staged.status());

    // Tamper a stored row as the migrator: the stage must fail its own internal verification.
    executeAsMigrator(
        "UPDATE market_data.candle_1m SET open = '9.99' WHERE dataset_id = '" + id + "'");

    StagingResult reconcile = stager.reconcile(new DatasetId(id), artifact);
    assertEquals(Status.QUARANTINED, reconcile.status(), () -> String.valueOf(reconcile));
    assertEquals("M1_MISMATCH", reconcile.category());

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT state FROM market_data.dataset_generation WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("QUARANTINED", rows.getString(1));
    }

    StagingResult after = stager.stage(new DatasetId(id), artifact);
    assertEquals(Status.REJECTED, after.status(), () -> String.valueOf(after));
    assertEquals("M1_QUARANTINED", after.category());
  }

  @Test
  void readerCannotReadStagingOrBaseTables() throws Exception {
    String id = ID_4;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());
    assertEquals(Status.STAGED, stager().stage(new DatasetId(id), artifact).status());

    try (var connection = connectAs(READER)) {
      expectAccessDenied(connection, "SELECT * FROM market_data.candle_1m LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_metadata LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_attestation LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_generation LIMIT 1");
    }
  }

  @Test
  void reconcileReturnsVerifiedStageUnchanged() throws Exception {
    String id = ID_5;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());

    TimescaleM1Stager stager = stager();
    StagingResult first = stager.stage(new DatasetId(id), artifact);
    StagingResult second = stager.stage(new DatasetId(id), artifact);
    StagingResult reconciled = stager.reconcile(new DatasetId(id), artifact);

    assertEquals(Status.STAGED, first.status(), () -> String.valueOf(first));
    assertEquals(Status.STAGED, second.status(), () -> String.valueOf(second));
    assertEquals(Status.STAGED, reconciled.status(), () -> String.valueOf(reconciled));
    assertEquals(first.staged(), second.staged(), "second stage must return the same stage");
    assertEquals(first.staged(), reconciled.staged(), "reconcile must return the same stage");

    assertEquals(2, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(1, generationState(id));
  }

  @Test
  void differentContentIdentityRejected() throws Exception {
    String id = ID_6;
    Path artifactA = base.resolve("snapshots").resolve(GENERATION_A);
    String digestA = writeArtifact(artifactA, bars());

    TimescaleM1Stager stager = stager();
    StagingResult staged = stager.stage(new DatasetId(id), artifactA);
    assertEquals(Status.STAGED, staged.status(), () -> String.valueOf(staged));

    Path artifactB = base.resolve("snapshots").resolve(GENERATION_B);
    String digestB = writeArtifact(artifactB, barsWith(new BigDecimal("1.25")));
    assertFalse(digestA.equals(digestB), "sanity: two artifacts must differ in digest");

    StagingResult rejected = stager.stage(new DatasetId(id), artifactB);
    assertEquals(Status.REJECTED, rejected.status(), () -> String.valueOf(rejected));
    assertEquals("M1_KEY_CONFLICT", rejected.category());

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT logical_digest FROM market_data.dataset_metadata"
                    + " WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals(digestA, rows.getString(1));
    }
    assertEquals(2, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(1, generationState(id));
    assertEquals(0, currentPointerCount(id));
  }

  @Test
  void quarantinedIdRejectsRetries() throws Exception {
    String id = ID_7;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());

    TimescaleM1Stager stager = stager();
    StagingResult staged = stager.stage(new DatasetId(id), artifact);
    assertEquals(Status.STAGED, staged.status());

    executeAsMigrator(
        "UPDATE market_data.dataset_attestation SET logical_digest = 'tampered'"
            + " WHERE dataset_id = '"
            + id
            + "'");

    StagingResult reconcile = stager.reconcile(new DatasetId(id), artifact);
    assertEquals(Status.QUARANTINED, reconcile.status(), () -> String.valueOf(reconcile));

    StagingResult retry = stager.stage(new DatasetId(id), artifact);
    assertEquals(Status.REJECTED, retry.status(), () -> String.valueOf(retry));
    assertEquals("M1_QUARANTINED", retry.category());

    StagingResult reconcileAgain = stager.reconcile(new DatasetId(id), artifact);
    assertEquals(Status.REJECTED, reconcileAgain.status(), () -> String.valueOf(reconcileAgain));
    assertEquals("M1_QUARANTINED", reconcileAgain.category());
  }

  @Test
  void publishedStateRejectedThroughProbe() throws Exception {
    String id = ID_PUB;
    // A committed PUBLISHED generation (out-of-band) for the same ID.
    executeAsMigrator(
        "INSERT INTO market_data.dataset_generation (dataset_id, state)"
            + " VALUES ('"
            + id
            + "', 'PUBLISHED')");

    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());

    TimescaleM1Stager stager =
        stagerWith(
            () -> {},
            () -> {
              throw new IllegalStateException("injected lock/state interruption");
            });
    StagingResult result = stager.stage(new DatasetId(id), artifact);

    assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
    assertEquals("M1_MISMATCH", result.category());
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT state FROM market_data.dataset_generation WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("PUBLISHED", rows.getString(1));
    }
  }

  @Test
  void concurrentSameIdAttemptsConvergeOnOneStage() throws Exception {
    String id = ID_8;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    writeArtifact(artifact, bars());

    TimescaleM1Stager stager = stager();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<StagingResult> first = pool.submit(() -> stager.stage(new DatasetId(id), artifact));
      Future<StagingResult> second = pool.submit(() -> stager.stage(new DatasetId(id), artifact));
      StagingResult r1 = first.get(60, TimeUnit.SECONDS);
      StagingResult r2 = second.get(60, TimeUnit.SECONDS);
      assertEquals(Status.STAGED, r1.status(), () -> String.valueOf(r1));
      assertEquals(Status.STAGED, r2.status(), () -> String.valueOf(r2));
    } finally {
      pool.shutdown();
    }

    assertEquals(2, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(1, generationState(id));

    // Phase 2: contradictory concurrent attempts on a fresh ID must not mix evidence.
    String id2 = ID_9;
    Path artifactA = base.resolve("snapshots").resolve(GENERATION_A + "-p2-a");
    String digestA = writeArtifact(artifactA, barsWith(new BigDecimal("1.25")));
    Path artifactB = base.resolve("snapshots").resolve(GENERATION_A + "-p2-b");
    String digestB = writeArtifact(artifactB, barsWith(new BigDecimal("1.00")));

    TimescaleM1Stager stagerB = stager();
    ExecutorService pool2 = Executors.newFixedThreadPool(2);
    StagingResult aResult;
    StagingResult bResult;
    try {
      Future<StagingResult> fa = pool2.submit(() -> stagerB.stage(new DatasetId(id2), artifactA));
      Future<StagingResult> fb = pool2.submit(() -> stagerB.stage(new DatasetId(id2), artifactB));
      aResult = fa.get(60, TimeUnit.SECONDS);
      bResult = fb.get(60, TimeUnit.SECONDS);
    } finally {
      pool2.shutdown();
    }
    assertEquals(1, generationState(id2));
    assertTrue(
        aResult.status() == Status.STAGED || bResult.status() == Status.STAGED,
        "exactly one artifact must stage");
    var winner = aResult.status() == Status.STAGED ? aResult : bResult;
    String winnerDigest = winner.staged().digest();
    assertTrue(
        winnerDigest.equals(digestA) || winnerDigest.equals(digestB),
        "winner digest must match one candidate artifact");
    assertEquals(2, candleRowCount(id2));
    assertEquals(1, metadataRowCount(id2));
    assertEquals(1, attestationRowCount(id2));
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT logical_digest, row_count FROM market_data.dataset_attestation"
                    + " WHERE dataset_id = '"
                    + id2
                    + "'")) {
      assertTrue(rows.next());
      assertEquals(winnerDigest, rows.getString(1));
      assertEquals(2, rows.getLong(2));
    }
    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT open, high, low, close FROM market_data.candle_1m"
                    + " WHERE dataset_id = '"
                    + id2
                    + "' ORDER BY bar_start")) {
      while (rows.next()) {
        BigDecimal expectedOpen =
            winnerDigest.equals(digestA) ? new BigDecimal("1.25") : new BigDecimal("1.00");
        assertEquals(0, expectedOpen.compareTo(rows.getBigDecimal(1)), () -> "mixed rows");
      }
    }
  }

  @Test
  void doesNotConsumeCallerOwnedIngress() throws Exception {
    String id = ID_INGRESS;
    try (Connection connection = connectAs(WRITER)) {
      connection.setAutoCommit(false);
      try (Statement statement = connection.createStatement()) {
        statement.execute("CREATE TEMP TABLE pg_temp.m1_ingress (contract_id text) ON COMMIT DROP");
        statement.execute("INSERT INTO pg_temp.m1_ingress (contract_id) VALUES ('sentinel')");
        SQLException begin =
            assertThrows(
                SQLException.class,
                () -> statement.execute("SELECT market_data.m1_begin('" + id + "')"));
        assertEquals("55000", begin.getSQLState(), begin::getMessage);
        connection.rollback();
      }
    }
    try (Connection connection = connectAs(WRITER)) {
      connection.setAutoCommit(false);
      try (Statement statement = connection.createStatement()) {
        statement.execute("CREATE TEMP TABLE pg_temp.m1_ingress (contract_id text) ON COMMIT DROP");
        statement.execute("INSERT INTO pg_temp.m1_ingress (contract_id) VALUES ('sentinel')");
        SQLException apply =
            assertThrows(
                SQLException.class,
                () ->
                    statement.execute(
                        "SELECT market_data.m1_apply('"
                            + id
                            + "'::uuid, '{}'::jsonb, '{}'::jsonb)"));
        assertEquals("55000", apply.getSQLState(), apply::getMessage);
        connection.rollback();
      }
    }
    assertEquals(
        0,
        queryLong(
            "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '" + id + "'"));
    assertEquals(0, candleRowCount(id));
  }

  @Test
  void zeroRowArtifactStagesWithExplicitCoverage() throws Exception {
    String id = ID_ZERO_ROW;
    Path artifact = base.resolve("snapshots").resolve(GENERATION_A);
    MarketDataMetadata zeroRowMetadata = zeroRowMetadata();
    String digest = CanonicalM1.write(artifact, List.<MinuteBar>of().stream(), zeroRowMetadata);
    assertNotNull(digest);

    TimescaleM1Stager stager =
        new TimescaleM1Stager(
            zeroRowMetadata,
            writerSource(),
            syntheticGate(),
            new DatabaseReadiness(writerSource(), WRITER));
    StagingResult result = stager.stage(new DatasetId(id), artifact);

    assertEquals(Status.STAGED, result.status(), () -> String.valueOf(result));
    assertNotNull(result.staged());
    assertEquals(new DatasetId(id), result.staged().id());
    assertEquals(digest, result.staged().digest());
    assertEquals(new CoverageAssessment(3, 0, 1, 2, 0, 0L), result.staged().coverage());

    assertEquals(0, candleRowCount(id));
    assertEquals(1, metadataRowCount(id));
    assertEquals(1, attestationRowCount(id));
    assertEquals(1, generationState(id));
    assertEquals(0, currentPointerCount(id));

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT source_identity, schema_version, logical_digest, frozen_metadata"
                    + " FROM market_data.dataset_metadata WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("synthetic-source", rows.getString(1));
      assertEquals("0.1", rows.getString(2));
      assertEquals(digest, rows.getString(3));
      String frozen = rows.getString(4);
      assertTrue(frozen.contains("synthetic-source"), frozen);
      assertTrue(frozen.contains("sha256-of-raw-fixture"), frozen);
    }

    try (var connection = connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT schema_version, logical_digest, row_count, coverage"
                    + " FROM market_data.dataset_attestation WHERE dataset_id = '"
                    + id
                    + "'")) {
      assertTrue(rows.next());
      assertEquals("0.1", rows.getString(1));
      assertEquals(digest, rows.getString(2));
      assertEquals(0, rows.getLong(3));
      String coverage = rows.getString(4);
      Map<String, Object> coverageMap = new JsonMapper().readValue(coverage, Map.class);
      assertEquals(3, ((Number) coverageMap.get("expected")).longValue());
      assertEquals(0, ((Number) coverageMap.get("observed")).longValue());
      assertEquals(1, ((Number) coverageMap.get("verifiedNoTrade")).longValue());
      assertEquals(2, ((Number) coverageMap.get("scheduledClosure")).longValue());
      assertEquals(0, ((Number) coverageMap.get("unknown")).longValue());
    }

    try (var connection = connectAs(READER)) {
      expectAccessDenied(connection, "SELECT * FROM market_data.candle_1m LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_metadata LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_attestation LIMIT 1");
      expectAccessDenied(connection, "SELECT * FROM market_data.dataset_generation LIMIT 1");
    }
  }
}
