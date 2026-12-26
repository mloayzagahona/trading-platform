package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.ScheduleVersion;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.OriginRevocationGate;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@Tag("db")
class TimescaleRollPreparationTest {
  private static final String PASSWORD = D4DatabaseFixture.PASSWORD;
  private static final String WRITER = D4DatabaseFixture.WRITER;
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final String ROOT = "ES";
  private static final String CONTRACT_A = "ESM1";
  private static final String CONTRACT_B = "ESZ1";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final Instant DAY_ONE_START = Instant.parse("2026-12-14T14:30:00Z");
  private static final Instant DAY_TWO_START = Instant.parse("2026-12-15T14:30:00Z");
  private static final Instant CLOSED_THROUGH = Instant.parse("2026-12-15T14:32:00Z");
  private static final Instant NOW = Instant.parse("2026-12-15T15:00:00Z");
  private static final String POLICY_DIGEST = "c".repeat(64);
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  @TempDir Path base;
  private static TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  /* ---------------- fixtures ---------------- */

  private static CalendarDefinition calendar() {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-14"),
                List.of(new PlannedRange(DAY_ONE_START, DAY_ONE_START.plusSeconds(120))),
                List.of()),
            new Day(
                LocalDate.parse("2026-12-15"),
                List.of(new PlannedRange(DAY_TWO_START, DAY_TWO_START.plusSeconds(120))),
                List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static MarketDataMetadata metadata() {
    return new MarketDataMetadata(
        SOURCE,
        List.of(
            new ContractTick(ROOT, "CME", "ES", CONTRACT_A, new BigDecimal("0.25")),
            new ContractTick(ROOT, "CME", "ES", CONTRACT_B, new BigDecimal("0.25"))),
        List.of(
            new CoverageWindow(CONTRACT_A, DAY_ONE_START, DAY_ONE_START.plusSeconds(120)),
            new CoverageWindow(CONTRACT_B, DAY_ONE_START, DAY_ONE_START.plusSeconds(120)),
            new CoverageWindow(CONTRACT_A, DAY_TWO_START, DAY_TWO_START.plusSeconds(120)),
            new CoverageWindow(CONTRACT_B, DAY_TWO_START, DAY_TWO_START.plusSeconds(120))),
        new ScheduleVersion("2026.12", DAY_ONE_START, CLOSED_THROUGH),
        List.of(),
        Map.of("schedule", "synthetic-schedule-hash"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MinuteBar bar(String contract, Instant start, String price, long volume) {
    return new MinuteBar(
        contract,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        new BigDecimal(price),
        new BigDecimal(price),
        new BigDecimal(price),
        new BigDecimal(price),
        volume,
        null,
        null,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        "synthetic");
  }

  private static List<MinuteBar> bars() {
    List<MinuteBar> bars = new ArrayList<>();
    for (int index = 0; index < 2; index++) {
      Instant dayOne = DAY_ONE_START.plusSeconds(index * 60L);
      Instant dayTwo = DAY_TWO_START.plusSeconds(index * 60L);
      bars.add(bar(CONTRACT_A, dayOne, "100.00", 5));
      bars.add(bar(CONTRACT_B, dayOne, "100.00", 2));
      bars.add(bar(CONTRACT_A, dayTwo, "101.00", 4));
      bars.add(bar(CONTRACT_B, dayTwo, "101.00", 6));
    }
    return bars;
  }

  private static RollPolicy policy() {
    PlannedRange listing =
        new PlannedRange(
            Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-06-01T00:00:00Z"));
    return new RollPolicy(
        "roll-v1",
        POLICY_DIGEST,
        1,
        List.of(
            new Candidate(
                ROOT,
                CONTRACT_A,
                LocalDate.parse("2026-12-18"),
                listing,
                Instant.parse("2027-06-01T00:00:00Z"),
                "approved-A",
                CutoffKind.OTHER_APPROVED),
            new Candidate(
                ROOT,
                CONTRACT_B,
                LocalDate.parse("2026-12-19"),
                listing,
                Instant.parse("2027-06-01T00:00:00Z"),
                "approved-B",
                CutoffKind.OTHER_APPROVED)));
  }

  private static OriginRevocationGate syntheticGate() {
    return new OriginRevocationGate(scope -> Origin.SYNTHETIC, RevocationGate.NONE);
  }

  private static SnapshotAccess accessFor(String id, OriginRevocationGate gate) {
    return new SnapshotAccess(
        datasetId -> new AccessScope(Operation.STORE, id, SOURCE, ACCOUNT, id, null),
        gate,
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private String stage(String id) {
    Path artifact = base.resolve("artifact-" + id);
    MarketDataMetadata metadata = metadata();
    String digest = CanonicalM1.write(artifact, bars().stream(), metadata);
    TimescaleM1Stager stager =
        new TimescaleM1Stager(
            metadata,
            DATABASE.writerSource(),
            syntheticGate(),
            new DatabaseReadiness(DATABASE.writerSource(), WRITER));
    StagingResult result = stager.stage(new DatasetId(id), artifact);
    assertEquals(StagingResult.Status.STAGED, result.status(), () -> String.valueOf(result));
    return digest;
  }

  private String prepareAggregates(String id, String digest) {
    TimescaleAggregatePreparation preparation =
        new TimescaleAggregatePreparation(
            DATABASE.writerSource(),
            new DatabaseReadiness(DATABASE.writerSource(), WRITER),
            accessFor(id, syntheticGate()));
    return preparation.prepare(
        new StagedDataset(new DatasetId(id), digest, new CoverageAssessment(8, 8, 0, 0, 0, 0L)),
        List.of(calendar()),
        Map.of(),
        CLOSED_THROUGH);
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  private long count(String table, String id) throws SQLException {
    return DATABASE.queryLong(
        "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = '" + id + "'");
  }

  private String aggregateMaterialization(String id) throws SQLException {
    StringBuilder value = new StringBuilder();
    try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                """
                SELECT contract_id, frame, bar_start, bar_end, availability, open, high, low,
                       close, volume, dollar_volume, trade_count, expected_trading_minutes,
                       observed_minutes, verified_no_trade_minutes, scheduled_closure_minutes,
                       unknown_minutes, quality
                FROM market_data.candle_aggregate
                WHERE dataset_id = '%s'
                ORDER BY contract_id, frame, bar_start
                """
                    .formatted(id))) {
      while (rows.next()) {
        value
            .append(rows.getString(1))
            .append('|')
            .append(rows.getString(2))
            .append('|')
            .append(rows.getTimestamp(3).toInstant())
            .append('|')
            .append(rows.getTimestamp(4).toInstant())
            .append('|')
            .append(rows.getTimestamp(5).toInstant())
            .append('|')
            .append(rows.getBigDecimal(6))
            .append('|')
            .append(rows.getBigDecimal(7))
            .append('|')
            .append(rows.getBigDecimal(8))
            .append('|')
            .append(rows.getBigDecimal(9))
            .append('|')
            .append(rows.getLong(10))
            .append('|')
            .append(rows.getString(11))
            .append('|')
            .append(rows.getString(12))
            .append('|')
            .append(rows.getLong(13))
            .append('|')
            .append(rows.getLong(14))
            .append('|')
            .append(rows.getLong(15))
            .append('|')
            .append(rows.getLong(16))
            .append('|')
            .append(rows.getLong(17))
            .append('|')
            .append(rows.getString(18))
            .append('\n');
      }
    }
    return value.toString();
  }

  /* ---------------- tests ---------------- */

  @Test
  void rollStoreAttestsProjectionAfterDecisions() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      String digest = stage(id);
      prepareAggregates(id, digest);
      String before = aggregateMaterialization(id);
      TimescaleRollPreparation preparation =
          new TimescaleRollPreparation(
              DATABASE.writerSource(),
              new DatabaseReadiness(DATABASE.writerSource(), WRITER),
              accessFor(id, syntheticGate()));

      String rollDigest =
          preparation.prepare(
              new StagedDataset(
                  new DatasetId(id), digest, new CoverageAssessment(8, 8, 0, 0, 0, 0L)),
              policy());

      assertNotNull(rollDigest);
      assertTrue(rollDigest.matches("[0-9a-f]{64}"), rollDigest);
      assertEquals(1, count("roll_attestation", id));
      assertEquals(1, count("roll_policy", id));
      assertEquals(1, count("roll_decision", id));
      assertEquals(
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.strict_eligibility WHERE dataset_id = '"
                  + id
                  + "'"),
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.bucket_definition WHERE dataset_id = '"
                  + id
                  + "' AND frame <> 'M1'"));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '"
                  + id
                  + "' AND state = 'STAGED'"));
      assertEquals(0, DATABASE.queryLong("SELECT count(*) FROM market_data.dataset_current"));
      assertEquals(before, aggregateMaterialization(id), "D4.1 rows must not change");

      try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT sequence, root, prior_contract_id, selected_contract_id, effective_time,
                         prior_volume, selected_volume, reason, policy_digest, unavailable
                  FROM market_data.roll_decision
                  WHERE dataset_id = '%s'
                  ORDER BY sequence
                  """
                      .formatted(id))) {
        assertTrue(rows.next());
        assertEquals(0, rows.getInt("sequence"));
        assertEquals(ROOT, rows.getString("root"));
        assertEquals(CONTRACT_A, rows.getString("selected_contract_id"));
        assertEquals(DAY_TWO_START, rows.getTimestamp("effective_time").toInstant());
        org.junit.jupiter.api.Assertions.assertNull(rows.getObject("prior_volume"));
        assertEquals(10L, rows.getLong("selected_volume"));
        assertEquals("WARMUP_SELECTED", rows.getString("reason"));
        assertEquals(POLICY_DIGEST, rows.getString("policy_digest"));
        assertFalse(rows.getBoolean("unavailable"));
        assertFalse(rows.next());
      }
      try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT eligible, reason, decision_reference
                  FROM market_data.strict_eligibility
                  WHERE dataset_id = '%s' AND contract_id = '%s' AND frame = 'D1'
                    AND bucket_start = '%s'
                  """
                      .formatted(id, CONTRACT_A, DAY_TWO_START))) {
        assertTrue(rows.next());
        assertTrue(rows.getBoolean("eligible"));
        assertNotNull(rows.getString("decision_reference"));
      }
      try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT eligible, reason
                  FROM market_data.strict_eligibility
                  WHERE dataset_id = '%s' AND contract_id = '%s' AND frame = 'D1'
                    AND bucket_start = '%s'
                  """
                      .formatted(id, CONTRACT_B, DAY_TWO_START))) {
        assertTrue(rows.next());
        assertFalse(rows.getBoolean("eligible"));
        assertEquals("INACTIVE_CONTRACT", rows.getString("reason"));
      }
      try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT policy_digest, decisions_digest, projection_digest,
                         roll_attestation_digest, mapping_digest
                  FROM market_data.roll_attestation
                  WHERE dataset_id = '%s'
                  """
                      .formatted(id))) {
        assertTrue(rows.next());
        assertEquals(POLICY_DIGEST, rows.getString("policy_digest"));
        assertNotNull(rows.getString("decisions_digest"));
        assertNotNull(rows.getString("projection_digest"));
        assertNotNull(rows.getString("mapping_digest"));
        assertEquals(rollDigest, rows.getString("roll_attestation_digest"));
      }

      String again =
          preparation.prepare(
              new StagedDataset(
                  new DatasetId(id), digest, new CoverageAssessment(8, 8, 0, 0, 0, 0L)),
              policy());
      assertEquals(rollDigest, again);
      assertEquals(1, count("roll_attestation", id));
      assertEquals(1, count("roll_decision", id));
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  @Test
  void denyStoreOnRetryPrecedesProtectedReadAndWrite() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      String digest = stage(id);
      prepareAggregates(id, digest);
      TimescaleRollPreparation allowed =
          new TimescaleRollPreparation(
              DATABASE.writerSource(),
              new DatabaseReadiness(DATABASE.writerSource(), WRITER),
              accessFor(id, syntheticGate()));
      String rollDigest =
          allowed.prepare(
              new StagedDataset(
                  new DatasetId(id), digest, new CoverageAssessment(8, 8, 0, 0, 0, 0L)),
              policy());
      long beforeDecisions = count("roll_decision", id);
      long beforeEligibility = count("strict_eligibility", id);

      AtomicInteger protectedCalls = new AtomicInteger();
      DataSource counting = new CountingDataSource(DATABASE.writerSource(), protectedCalls);
      OriginRevocationGate deniedGate =
          new OriginRevocationGate(scope -> Origin.UNKNOWN, RevocationGate.NONE);
      TimescaleRollPreparation denied =
          new TimescaleRollPreparation(
              counting,
              new DatabaseReadiness(DATABASE.writerSource(), WRITER),
              accessFor(id, deniedGate));

      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () ->
                  denied.prepare(
                      new StagedDataset(
                          new DatasetId(id), digest, new CoverageAssessment(8, 8, 0, 0, 0, 0L)),
                      policy()));
      expectCategory(failure, "DATA_ACCESS_DENIED");
      assertEquals(0, protectedCalls.get());
      assertEquals(beforeDecisions, count("roll_decision", id));
      assertEquals(beforeEligibility, count("strict_eligibility", id));
      assertEquals(1, count("roll_attestation", id));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.roll_attestation WHERE dataset_id = '"
                  + id
                  + "' AND roll_attestation_digest = '"
                  + rollDigest
                  + "'"));
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  static Stream<Arguments> preReadFailures() {
    return Stream.of(
        Arguments.of("database readiness failure", true),
        Arguments.of("access interface failure", false));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("preReadFailures")
  void readinessOrInterfaceFailurePrecedesProtectedRead(String name, boolean readinessFailure) {
    String id = UUID.randomUUID().toString();
    AtomicInteger protectedCalls = new AtomicInteger();
    DataSource counting = new CountingDataSource(DATABASE.writerSource(), protectedCalls);
    DatabaseReadiness readiness =
        readinessFailure
            ? new DatabaseReadiness(new FailingDataSource(), WRITER)
            : new DatabaseReadiness(DATABASE.writerSource(), WRITER);
    SnapshotAccess access =
        readinessFailure
            ? accessFor(id, syntheticGate())
            : new SnapshotAccess(
                datasetId -> {
                  throw new IllegalStateException("interface failure " + SENTINEL);
                },
                syntheticGate(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    TimescaleRollPreparation preparation =
        new TimescaleRollPreparation(counting, readiness, access);

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                preparation.prepare(
                    new StagedDataset(
                        new DatasetId(id),
                        "a".repeat(64),
                        new CoverageAssessment(1, 1, 0, 0, 0, 0L)),
                    policy()));
    expectCategory(failure, readinessFailure ? "DB_UNREACHABLE" : "DATA_ACCESS_DENIED");
    assertEquals(0, protectedCalls.get());
  }

  private static final class CountingDataSource implements DataSource {
    private final DataSource delegate;
    private final AtomicInteger calls;

    CountingDataSource(DataSource delegate, AtomicInteger calls) {
      this.delegate = delegate;
      this.calls = calls;
    }

    @Override
    public Connection getConnection() throws SQLException {
      calls.incrementAndGet();
      return delegate.getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      calls.incrementAndGet();
      return delegate.getConnection(username, password);
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }

  private static final class FailingDataSource implements DataSource {
    @Override
    public Connection getConnection() throws SQLException {
      throw new SQLException("synthetic failure " + SENTINEL);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      throw new SQLException("synthetic failure " + SENTINEL);
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }
}
