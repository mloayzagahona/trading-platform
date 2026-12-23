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
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketDataMetadata.ScheduleVersion;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TimescaleAggregatePreparationTest {
  private static final String PASSWORD = D4DatabaseFixture.PASSWORD;
  private static final String WRITER = D4DatabaseFixture.WRITER;
  private static final String READER = D4DatabaseFixture.READER;
  private static final String MIGRATOR = D4DatabaseFixture.MIGRATOR;
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(600);
  private static final Instant CLOSED_THROUGH = END;
  private static final Instant NOW = Instant.parse("2026-12-18T15:00:00Z");
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();

  @TempDir Path base;

  private static java.util.TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = java.util.TimeZone.getDefault();
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      java.util.TimeZone.setDefault(previousTimeZone);
    }
  }

  /* ---------------- fixtures and helpers ---------------- */

  private static CalendarDefinition calendar(String root, Instant start, Instant end) {
    Day day =
        new Day(LocalDate.parse("2026-12-18"), List.of(new PlannedRange(start, end)), List.of());
    String digest = CalendarDefinition.computeDigest(root, "2026.12", NEW_YORK, List.of(day));
    return new CalendarDefinition(root, "2026.12", digest, NEW_YORK, List.of(day));
  }

  private static MarketDataMetadata metadata(List<MinuteBar> bars, List<NoTradeEvidence> noTrade) {
    return new MarketDataMetadata(
        SOURCE,
        List.of(
            new ContractTick(ROOT, "CME", "ES", CONTRACT, new BigDecimal("0.0000000000000001"))),
        List.of(new CoverageWindow(CONTRACT, START, END)),
        new ScheduleVersion("2026.12", START, END.plusSeconds(3600)),
        noTrade,
        Map.of("schedule", "synthetic-schedule-hash"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MinuteBar bar(
      Instant start,
      String open,
      String high,
      String low,
      String close,
      long volume,
      String dollarVolume,
      Long tradeCount) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        volume,
        dollarVolume == null ? null : new BigDecimal(dollarVolume),
        tradeCount,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        "synthetic");
  }

  private static List<MinuteBar> observedFirstHalf() {
    List<MinuteBar> bars = new ArrayList<>();
    bars.add(bar(START, "10.0000000000000001", "12", "9", "11", 2, "0.1", 2L));
    bars.add(bar(START.plusSeconds(60), "11", "13", "10", "12", 3, "0.2", 3L));
    for (int index = 2; index < 5; index++) {
      bars.add(bar(START.plusSeconds(index * 60L), "12", "13", "11", "12", 1, "0.1", 1L));
    }
    return bars;
  }

  private static List<NoTradeEvidence> noTradeSecondHalf() {
    List<NoTradeEvidence> evidence = new ArrayList<>();
    for (int index = 5; index < 10; index++) {
      evidence.add(
          new NoTradeEvidence(
              CONTRACT,
              START.plusSeconds(index * 60L),
              NoTradeEvidence.Kind.NO_TRADE,
              "proven no trade"));
    }
    return evidence;
  }

  private static MarketDataMetadata standardMetadata() {
    return metadata(observedFirstHalf(), noTradeSecondHalf());
  }

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  private static SnapshotAccess accessFor(String datasetId, EntitlementGate gate) {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, datasetId, null),
        gate,
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static SnapshotAccess syntheticAccess(String datasetId) {
    return accessFor(datasetId, syntheticGate());
  }

  private String stage(String id, MarketDataMetadata metadata, List<MinuteBar> bars) {
    Path artifact = base.resolve("artifact-" + id);
    String digest = CanonicalM1.write(artifact, bars.stream(), metadata);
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

  private TimescaleAggregatePreparation preparation(DataSource source, SnapshotAccess access) {
    return new TimescaleAggregatePreparation(
        source, new DatabaseReadiness(DATABASE.writerSource(), WRITER), access);
  }

  private StagedDataset staged(String id, String digest, Instant start, Instant end) {
    return new StagedDataset(new DatasetId(id), digest, new CoverageAssessment(10, 5, 5, 0, 0, 0L));
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  private long d4RowCount(String id) throws SQLException {
    long count = 0;
    for (String table :
        List.of(
            "calendar_definition",
            "bucket_definition",
            "bucket_membership",
            "candle_aggregate",
            "aggregate_attestation")) {
      count +=
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = '" + id + "'");
    }
    return count;
  }

  /* ---------------- tests ---------------- */

  @Test
  void sqlMatchesJavaAcrossAllSevenFrames() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      MarketDataMetadata metadata = standardMetadata();
      CalendarDefinition calendar = calendar(ROOT, START, END);
      String digest = stage(id, metadata, observedFirstHalf());
      TimescaleAggregatePreparation preparation =
          preparation(DATABASE.writerSource(), syntheticAccess(id));

      String parityDigest =
          preparation.prepare(
              staged(id, digest, START, END), List.of(calendar), Map.of(), CLOSED_THROUGH);

      assertNotNull(parityDigest);
      assertTrue(parityDigest.matches("[0-9a-f]{64}"), parityDigest);
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '"
                  + id
                  + "' AND state = 'STAGED'"));
      assertEquals(
          0,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_current WHERE dataset_id = '" + id + "'"));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.aggregate_attestation WHERE dataset_id = '"
                  + id
                  + "' AND parity_digest = '"
                  + parityDigest
                  + "'"));

      for (String frame : List.of("M5", "M15", "M30", "H1", "H4", "D1", "W1")) {
        assertTrue(
            DATABASE.queryLong(
                    "SELECT count(*) FROM market_data.bucket_definition WHERE dataset_id = '"
                        + id
                        + "' AND frame = '"
                        + frame
                        + "'")
                >= 1,
            () -> "missing bucket definitions for " + frame);
        assertTrue(
            DATABASE.queryLong(
                    "SELECT count(*) FROM market_data.candle_aggregate WHERE dataset_id = '"
                        + id
                        + "' AND frame = '"
                        + frame
                        + "'")
                >= 1,
            () -> "missing SQL aggregate for " + frame);
      }

      try (Connection connection = DATABASE.connectAs(WRITER);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT bucket_start, bar_end, availability, open, high, low, close, volume,
                         dollar_volume, trade_count, expected_trading_minutes, observed_minutes,
                         verified_no_trade_minutes, scheduled_closure_minutes, unknown_minutes,
                         quality, actual_end
                  FROM market_data.aggregate_rows('%s'::uuid)
                  WHERE contract_id = 'ESM1' AND frame = 'M5'
                  ORDER BY bucket_start
                  """
                      .formatted(id))) {
        assertTrue(rows.next());
        assertEquals(new BigDecimal("10.0000000000000001"), rows.getBigDecimal("open"));
        assertEquals(0, new BigDecimal("13").compareTo(rows.getBigDecimal("high")));
        assertEquals(0, new BigDecimal("9").compareTo(rows.getBigDecimal("low")));
        assertEquals(0, new BigDecimal("12").compareTo(rows.getBigDecimal("close")));
        assertEquals(8L, rows.getLong("volume"));
        assertEquals(0, new BigDecimal("0.6").compareTo(rows.getBigDecimal("dollar_volume")));
        assertEquals(Long.valueOf(8L), rows.getLong("trade_count"));
        assertEquals(5, rows.getLong("expected_trading_minutes"));
        assertEquals(5, rows.getLong("observed_minutes"));
        assertEquals(0, rows.getLong("verified_no_trade_minutes"));
        assertEquals(0, rows.getLong("scheduled_closure_minutes"));
        assertEquals(0, rows.getLong("unknown_minutes"));
        assertEquals("COMPLETE", rows.getString("quality"));
        assertEquals(
            rows.getTimestamp("actual_end").toInstant(), rows.getTimestamp("bar_end").toInstant());
        assertEquals(
            rows.getTimestamp("actual_end").toInstant(),
            rows.getTimestamp("availability").toInstant());
        assertTrue(rows.next(), "expected the empty second M5 definition row");
        assertEquals(5, rows.getLong("expected_trading_minutes"));
        assertEquals(0, rows.getLong("observed_minutes"));
        assertEquals(5, rows.getLong("verified_no_trade_minutes"));
        assertEquals("COMPLETE", rows.getString("quality"));
        assertTrue(rows.getObject("open") == null, "empty bucket must have no price row");
        assertFalse(rows.next());
      }
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  static Stream<Arguments> parityMutations() {
    return Stream.of(
        Arguments.of(
            "key",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.contractId = "WRONG-CONTRACT";
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "value",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.open = new BigDecimal("1");
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "null",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.dollarVolume = null;
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "coverage",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.observedMinutes = row.observedMinutes + 1;
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "quality",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.quality = "UNKNOWN_GAP";
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "end",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.actualEnd = row.actualEnd.plusSeconds(60);
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "availability",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
                  ControlledAggregateSql.Row row =
                      new ControlledAggregateSql.Row(changed.getFirst());
                  row.availability = row.availability.plusSeconds(60);
                  changed.set(0, row);
                  return changed;
                }),
        Arguments.of(
            "omitted empty definition",
            (UnaryOperator<List<ControlledAggregateSql.Row>>)
                rows -> {
                  List<ControlledAggregateSql.Row> changed = new ArrayList<>();
                  boolean removed = false;
                  for (ControlledAggregateSql.Row row : rows) {
                    if (!removed && !row.hasCandle) {
                      removed = true;
                      continue;
                    }
                    changed.add(new ControlledAggregateSql.Row(row));
                  }
                  if (!removed) {
                    throw new AssertionError("fixture must include an empty definition");
                  }
                  return changed;
                }));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("parityMutations")
  void parityFailureRollsBackEveryPreparationRow(
      String name, UnaryOperator<List<ControlledAggregateSql.Row>> corrupter) throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      MarketDataMetadata metadata = standardMetadata();
      CalendarDefinition calendar = calendar(ROOT, START, END);
      String digest = stage(id, metadata, observedFirstHalf());
      TimescaleAggregatePreparation preparation =
          new TimescaleAggregatePreparation(
              DATABASE.writerSource(),
              new DatabaseReadiness(DATABASE.writerSource(), WRITER),
              syntheticAccess(id),
              corrupter);

      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () ->
                  preparation.prepare(
                      staged(id, digest, START, END), List.of(calendar), Map.of(), CLOSED_THROUGH));
      expectCategory(failure, "MD_PARITY_MISMATCH");
      assertEquals(0, d4RowCount(id));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '"
                  + id
                  + "' AND state = 'STAGED'"));
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  @Test
  void rejectsClosedThroughOutsideFrozenScope() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      MarketDataMetadata metadata = standardMetadata();
      CalendarDefinition calendar = calendar(ROOT, START, END);
      String digest = stage(id, metadata, observedFirstHalf());
      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () ->
                  preparation(DATABASE.writerSource(), syntheticAccess(id))
                      .prepare(
                          staged(id, digest, START, END),
                          List.of(calendar),
                          Map.of(),
                          END.minusSeconds(60)));
      expectCategory(failure, "MD_AGGREGATE_INVALID");
      assertEquals(0, d4RowCount(id));
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  @Test
  void preparesFullyEvidencedZeroRowGeneration() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      Instant end = START.plusSeconds(120);
      List<NoTradeEvidence> evidence =
          List.of(
              new NoTradeEvidence(
                  CONTRACT, START, NoTradeEvidence.Kind.NO_TRADE, "proven no trade"),
              new NoTradeEvidence(
                  CONTRACT,
                  START.plusSeconds(60),
                  NoTradeEvidence.Kind.NO_TRADE,
                  "proven no trade"));
      MarketDataMetadata metadata =
          new MarketDataMetadata(
              SOURCE,
              List.of(new ContractTick(ROOT, "CME", "ES", CONTRACT, new BigDecimal("0.25"))),
              List.of(new CoverageWindow(CONTRACT, START, end)),
              new ScheduleVersion("2026.12", START, end),
              evidence,
              Map.of("schedule", "synthetic-schedule-hash"),
              new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
      CalendarDefinition calendar = calendar(ROOT, START, end);
      String digest = stage(id, metadata, List.of());
      StagedDataset staged =
          new StagedDataset(new DatasetId(id), digest, new CoverageAssessment(2, 0, 2, 0, 0, 0L));

      String parityDigest =
          preparation(DATABASE.writerSource(), syntheticAccess(id))
              .prepare(staged, List.of(calendar), Map.of(), end);

      assertTrue(parityDigest.matches("[0-9a-f]{64}"));
      assertTrue(
          DATABASE.queryLong(
                  "SELECT count(*) FROM market_data.bucket_definition WHERE dataset_id = '"
                      + id
                      + "' AND frame <> 'M1'")
              > 0);
      assertEquals(
          0,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.candle_aggregate WHERE dataset_id = '" + id + "'"));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.aggregate_attestation WHERE dataset_id = '"
                  + id
                  + "'"));
      try (Connection connection = DATABASE.connectAs(WRITER);
          var statement = connection.createStatement();
          var rows =
              statement.executeQuery(
                  """
                  SELECT observed_minutes, verified_no_trade_minutes, quality, has_candle
                  FROM market_data.aggregate_rows('%s'::uuid)
                  WHERE frame = 'M5'
                  """
                      .formatted(id))) {
        assertTrue(rows.next());
        assertEquals(0, rows.getLong("observed_minutes"));
        assertEquals(2, rows.getLong("verified_no_trade_minutes"));
        assertFalse(rows.getBoolean("has_candle"));
        assertNotNull(rows.getString("quality"));
      }
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  @Test
  void rejectsSqlIntegerOverflowAndRollsBack() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      Instant end = START.plusSeconds(120);
      List<MinuteBar> bars =
          List.of(
              bar(START, "10", "11", "9", "10", Long.MAX_VALUE, null, null),
              bar(START.plusSeconds(60), "10", "11", "9", "10", 1, null, null));
      MarketDataMetadata metadata =
          new MarketDataMetadata(
              SOURCE,
              List.of(new ContractTick(ROOT, "CME", "ES", CONTRACT, new BigDecimal("0.25"))),
              List.of(new CoverageWindow(CONTRACT, START, end)),
              new ScheduleVersion("2026.12", START, end),
              List.of(),
              Map.of("schedule", "synthetic-schedule-hash"),
              new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
      CalendarDefinition calendar = calendar(ROOT, START, end);
      String digest = stage(id, metadata, bars);
      StagedDataset staged =
          new StagedDataset(new DatasetId(id), digest, new CoverageAssessment(2, 2, 0, 0, 0, 0L));

      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () ->
                  preparation(DATABASE.writerSource(), syntheticAccess(id))
                      .prepare(staged, List.of(calendar), Map.of(), end));
      expectCategory(failure, "MD_AGGREGATE_INVALID");
      assertEquals(0, d4RowCount(id));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '"
                  + id
                  + "' AND state = 'STAGED'"));
    } finally {
      DATABASE.deleteGeneration(id);
    }
  }

  static Stream<Arguments> denialCases() {
    Instant now = NOW;
    return Stream.of(
        Arguments.of(
            "unverified origin",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.UNKNOWN,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id -> (scope, decision) -> Optional.empty(),
            false),
        Arguments.of(
            "missing approval",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.LICENSED,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id -> (scope, decision) -> Optional.empty(),
            false),
        Arguments.of(
            "expired approval",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.LICENSED,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id ->
                    (scope, decision) ->
                        Optional.of(
                            new EntitlementEvidence(
                                "approval",
                                ACCOUNT,
                                SOURCE,
                                Set.of(Operation.STORE),
                                Set.of(id),
                                null,
                                now.minusSeconds(600),
                                now.minusSeconds(1),
                                true)),
            false),
        Arguments.of(
            "insufficient approval",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.LICENSED,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id ->
                    (scope, decision) ->
                        Optional.of(
                            new EntitlementEvidence(
                                "approval",
                                ACCOUNT,
                                SOURCE,
                                Set.of(Operation.REPLAY),
                                Set.of(id),
                                null,
                                now.minusSeconds(600),
                                now.plusSeconds(600),
                                true)),
            false),
        Arguments.of(
            "wrong source",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.LICENSED,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id ->
                    (scope, decision) ->
                        Optional.of(
                            new EntitlementEvidence(
                                "approval",
                                ACCOUNT,
                                "other-source",
                                Set.of(Operation.STORE),
                                Set.of(id),
                                null,
                                now.minusSeconds(600),
                                now.plusSeconds(600),
                                true)),
            false),
        Arguments.of(
            "wrong account",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.LICENSED,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id ->
                    (scope, decision) ->
                        Optional.of(
                            new EntitlementEvidence(
                                "approval",
                                "other-account",
                                SOURCE,
                                Set.of(Operation.STORE),
                                Set.of(id),
                                null,
                                now.minusSeconds(600),
                                now.plusSeconds(600),
                                true)),
            false),
        Arguments.of(
            "wrong dataset",
            (java.util.function.Function<String, InputOriginVerifier>)
                id -> scope -> Origin.SYNTHETIC,
            (java.util.function.Function<
                    String, com.melg.trading.marketdata.governance.EntitlementLookup>)
                id -> (scope, decision) -> Optional.empty(),
            true));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("denialCases")
  void storeDenialPrecedesStageRead(
      String name,
      java.util.function.Function<String, InputOriginVerifier> originsFactory,
      java.util.function.Function<String, com.melg.trading.marketdata.governance.EntitlementLookup>
          lookupFactory,
      boolean wrongDatasetScope)
      throws Exception {
    String id = UUID.randomUUID().toString();
    AtomicInteger protectedCalls = new AtomicInteger();
    DataSource counting = new CountingDataSource(DATABASE.writerSource(), protectedCalls);
    EntitlementGate gate = new EntitlementGate(originsFactory.apply(id), lookupFactory.apply(id));
    SnapshotAccess access =
        new SnapshotAccess(
            datasetId -> {
              String scopeDataset = wrongDatasetScope ? "other-dataset" : id;
              return new AccessScope(
                  Operation.STORE, datasetId.value(), SOURCE, ACCOUNT, scopeDataset, null);
            },
            gate,
            Clock.fixed(NOW, ZoneOffset.UTC));
    TimescaleAggregatePreparation preparation =
        new TimescaleAggregatePreparation(
            counting, new DatabaseReadiness(DATABASE.writerSource(), WRITER), access);

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                preparation.prepare(
                    new StagedDataset(
                        new DatasetId(id),
                        "a".repeat(64),
                        new CoverageAssessment(1, 1, 0, 0, 0, 0L)),
                    List.of(),
                    Map.of(),
                    START.plusSeconds(60)));
    expectCategory(failure, "DATA_ACCESS_DENIED");
    assertEquals(0, protectedCalls.get(), "denial must precede protected read");
    assertEquals(0, d4RowCount(id));
  }

  @Test
  void readinessFailurePrecedesProtectedReads() throws Exception {
    String id = UUID.randomUUID().toString();
    AtomicInteger protectedCalls = new AtomicInteger();
    DataSource counting = new CountingDataSource(DATABASE.writerSource(), protectedCalls);
    TimescaleAggregatePreparation preparation =
        new TimescaleAggregatePreparation(
            counting, new DatabaseReadiness(new FailingDataSource(), WRITER), syntheticAccess(id));

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                preparation.prepare(
                    new StagedDataset(
                        new DatasetId(id),
                        "a".repeat(64),
                        new CoverageAssessment(1, 1, 0, 0, 0, 0L)),
                    List.of(),
                    Map.of(),
                    START.plusSeconds(60)));
    expectCategory(failure, "DB_UNREACHABLE");
    assertEquals(0, protectedCalls.get(), "readiness failure must precede protected read");
  }

  @Test
  void sameInputRetryReturnsSameDigestAndConflictsDoNotOverwrite() throws Exception {
    String id = UUID.randomUUID().toString();
    try {
      MarketDataMetadata metadata = standardMetadata();
      CalendarDefinition calendar = calendar(ROOT, START, END);
      String digest = stage(id, metadata, observedFirstHalf());
      AtomicInteger gateCalls = new AtomicInteger();
      EntitlementGate gate =
          new EntitlementGate(
              scope -> {
                gateCalls.incrementAndGet();
                return Origin.SYNTHETIC;
              },
              (scope, now) -> Optional.empty());
      TimescaleAggregatePreparation preparation =
          preparation(DATABASE.writerSource(), accessFor(id, gate));
      StagedDataset staged = staged(id, digest, START, END);

      String first = preparation.prepare(staged, List.of(calendar), Map.of(), CLOSED_THROUGH);
      long definitionCount =
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.bucket_definition WHERE dataset_id = '" + id + "'");
      String second = preparation.prepare(staged, List.of(calendar), Map.of(), CLOSED_THROUGH);

      assertEquals(first, second);
      assertEquals(2, gateCalls.get(), "retry must evaluate the gate again");
      assertEquals(
          definitionCount,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.bucket_definition WHERE dataset_id = '"
                  + id
                  + "'"));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.aggregate_attestation WHERE dataset_id = '"
                  + id
                  + "'"));

      SnapshotException conflict =
          assertThrows(
              SnapshotException.class,
              () ->
                  preparation.prepare(
                      staged, List.of(calendar), Map.of(), CLOSED_THROUGH.plusSeconds(60)));
      expectCategory(conflict, "MD_AGGREGATE_INVALID");
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.aggregate_attestation WHERE dataset_id = '"
                  + id
                  + "' AND parity_digest = '"
                  + first
                  + "'"));
    } finally {
      DATABASE.deleteGeneration(id);
    }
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
    public <T> T unwrap(Class<T> iface) throws SQLException {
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
