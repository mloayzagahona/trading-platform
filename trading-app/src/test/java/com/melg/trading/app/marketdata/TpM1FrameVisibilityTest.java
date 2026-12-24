package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.dataset.CalendarBucketMapper;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Task 2.5 Step 7 (master-spec test T12): visibility and truncation semantics of precomputed higher
 * frames on TP-M1-shaped data. Master spec §4.4: "Precomputed aggregates are not visible until
 * their actual closes (and modeled availability) at replay watermark" and "Exclude truncated
 * intraday, partial-range and unknown-gap bars from strict patterns, retain observed data for risk
 * monitoring" (TP-M1-R10).
 *
 * <p>Reachability finding (recorded per the plan boundary note): the two D5 mechanisms named in the
 * plan — {@code ClosedTa4jSeries} (trading-analysis) and {@code ReplayRollState}
 * (trading-backtesting) — are both package-private in their modules, and {@code
 * ClosedTa4jSeriesTest} is another module's test class with no test-jar dependency, so trading-app
 * tests can neither import nor drive them directly. Their watermark gate is uniformly the predicate
 * {@code availability.isAfter(watermark)} over snapshot-bar availability — which equals the
 * bucket's actual-close instant ({@code SnapshotBar#availability()} delegates to {@code
 * BucketBar#actualEnd()}, documented as "availability equals the actual exclusive end"). This test
 * therefore pins the data contract those gates read, on persisted TP-M1 outputs: availability /
 * actual-end fidelity on every aggregate row, reducer-to-persisted close-instant identity, and the
 * truncated flag plus fully retained observed data on the clipped final bucket. DB-path watermark
 * enforcement in production replay lands with task 3.5; strategy-side consumption lands with
 * C01/C02 — the existing {@code !truncated()} consumers ({@code BacktestRun}:159, {@code
 * WarmupHistory}:24, {@code JadeCapStrategy}:102, {@code TtfmStrategyInstance}:123) act on
 * MINUTE_1-shaped in-process bars, and none yet reads aggregate-frame persisted flags. Every value
 * is synthetic; harness idioms mirror {@link TpM1AggregateParityIntegrationTest}.
 */
class TpM1FrameVisibilityTest {
  /** Literal persisted by {@code TimescaleAggregatePreparation.SCHEMA_VERSION} on disk. */
  private static final String SCHEMA_VERSION = "d4-aggregate/v1";

  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();

  @TempDir Path dir;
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

  /**
   * Precomputed H4/D1 buckets are invisible until their actual close at the replay watermark: every
   * persisted row's modeled availability equals its actual-close instant, the clipped final H4
   * really closed at session end hours before its nominal grid-cell boundary, and a mid-session
   * watermark admits only buckets already closed by the production gate predicate {@code
   * availability.isAfter(watermark)}.
   */
  @Test
  void precomputedH4InvisibleBeforeActualCloseAtWatermark() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.h4GridMechanismWindow(), TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000c01");
    var outcome = collect(shape, dataset, "rights-ref-t12-visibility");
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    String digest = outcome.aggregateParityDigest();
    assertNotNull(digest, "the seam must attach an aggregate parity digest");
    assertFalse(digest.isBlank());
    assertEquals(
        SCHEMA_VERSION,
        scalar(attestationSql(dataset, "schema_version")),
        "the attested generation must carry the verified schema-version literal");

    var prepared = reconstruct(shape, dataset);
    Instant midSession = Instant.parse("2026-10-28T19:00:00Z");

    // Modeled-availability fidelity: no row ever claims availability before its actual close —
    // the single observable every replay watermark gate reads (§4.4 persistence mandate).
    for (ControlledAggregateSql.Row row : prepared.sqlRows()) {
      assertEquals(
          row.actualEnd,
          row.availability,
          () ->
              "availability must equal the actual-close instant: "
                  + row.frame
                  + " bucket "
                  + row.bucketStart);
    }

    // The session-clipped trailing H4 (scheduled 14:00–16:00 EDT inside the 14:00–18:00 cell)
    // really closed at session end, hours before the nominal cell boundary: a consumer must never
    // treat it as a completed four-hour bar before its actual close.
    var tail = row(prepared, MarketFrame.H4, Instant.parse("2026-10-28T18:00:00Z"));
    assertTrue(tail.truncated);
    assertEquals(Instant.parse("2026-10-28T20:00:00Z"), tail.actualEnd);
    assertTrue(
        tail.actualEnd.isBefore(Instant.parse("2026-10-28T22:00:00Z")),
        "the actual close precedes the nominal 14–18 EDT cell end");

    // Reducer-to-persisted close-instant identity: the Java reduction carries the same actual end
    // as the persisted row, exposed as the bucket-bar availability the closed-series machinery
    // gates on (SnapshotBar#availability() delegates to BucketBar#actualEnd()).
    ReducedBucket tailJava =
        javaRow(prepared, MarketFrame.H4, Instant.parse("2026-10-28T18:00:00Z"));
    assertTrue(tailJava.bar().isPresent(), "the clipped H4 must carry its observed bar");
    assertEquals(tail.actualEnd, tailJava.bar().get().actualEnd());
    assertEquals(tail.actualEnd, tailJava.bar().get().availability());

    // Watermark-gate fields at a mid-session watermark (19:00Z, inside the trailing bucket): the
    // gate predicate availability.isAfter(watermark) excludes the open bucket and admits the
    // already-closed ones — replay sees closed history only (ReplayPriceSelection, ReplayRollState
    // seeding, and ClosedTa4jSeries.append apply this same field comparison).
    var filled = row(prepared, MarketFrame.H4, Instant.parse("2026-10-28T10:00:00Z"));
    assertFalse(filled.truncated, "the full-cell contrast bucket must not truncate");
    assertEquals(Instant.parse("2026-10-28T14:00:00Z"), filled.actualEnd);
    assertFalse(
        filled.actualEnd.isAfter(midSession),
        "a bucket closed before the watermark must be visible to replay");
    assertTrue(
        tail.actualEnd.isAfter(midSession),
        "an open bucket must be excluded by every availability.isAfter(watermark) gate");
    var lastD1 = row(prepared, MarketFrame.D1, Instant.parse("2026-11-26T14:00:00Z"));
    assertTrue(
        lastD1.actualEnd.isAfter(midSession),
        "a later session's daily bucket must stay invisible at an earlier watermark");
  }

  /**
   * R10 truncation semantics on the clipped final H4: the strict-pattern exclusion markers ({@code
   * truncated}, {@code TRUNCATED} quality) are pinned beside full retention of the observed OHLCV,
   * totals, counters, and candle presence — exclusion without deletion (Review Focus 1). The
   * shortened-session micro H4 repeats the pair at reduced scale. Aggregate-frame flag consumption
   * lands with C01/C02; until then this pins the flag-and-data contract future strict-pattern
   * consumers will read (see class javadoc for the recorded boundary).
   */
  @Test
  void truncatedFinalH4ExcludedFromStrictPatternsButRetainedForRisk() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.h4GridMechanismWindow(), TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000c02");
    var outcome = collect(shape, dataset, "rights-ref-t12-truncation");
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());

    var prepared = reconstruct(shape, dataset);

    // Exclusion markers: a strict pattern evaluator filters on exactly these fields.
    var tail = row(prepared, MarketFrame.H4, Instant.parse("2026-10-28T18:00:00Z"));
    assertTrue(tail.truncated, "the session-clipped final H4 must carry the truncation flag");
    assertEquals("TRUNCATED", tail.quality);

    // Retained observed data: every risk-relevant value survives intact beside the flags.
    assertNotNull(tail.open);
    assertNotNull(tail.high);
    assertNotNull(tail.low);
    assertNotNull(tail.close);
    assertNotNull(tail.volume);
    assertTrue(tail.volume > 0, "observed volume must survive for risk monitoring");
    assertNotNull(tail.dollarVolume);
    assertNotNull(tail.tradeCount);
    assertEquals(120L, tail.expectedTradingMinutes);
    assertEquals(
        120L, tail.observedMinutes, "the clipped window is fully observed — nothing missing");
    assertTrue(tail.hasCandle);
    assertFalse(tail.partialRange);
    assertEquals(0L, tail.unknownMinutes);
    assertEquals(0L, tail.verifiedNoTradeMinutes);
    assertEquals(0L, tail.scheduledClosureMinutes);
    assertEquals(tail.actualEnd, tail.barEnd);
    assertEquals(tail.actualEnd, tail.availability);

    // The shortened-session micro H4 repeats the pair at reduced scale: flagged, fully observed,
    // nothing fabricated.
    var shortH4 = row(prepared, MarketFrame.H4, Instant.parse("2026-11-26T14:00:00Z"));
    assertTrue(shortH4.truncated, "the micro session still clips its H4 cell");
    assertEquals(4L, shortH4.expectedTradingMinutes);
    assertEquals(4L, shortH4.observedMinutes);
    assertNotNull(shortH4.close);
    assertNotNull(shortH4.volume);
    assertTrue(shortH4.volume > 0);
  }

  /** Composes host, stub provider, real stager, and clean generation over the shared fixture. */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape, DatasetId dataset, String rightsReference)
      throws Exception {
    Path base = dir.resolve(dataset.value());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Files.createDirectories(base);
    Path calendarFile = base.resolve("calendar.yaml");
    Files.writeString(calendarFile, shape.calendarYaml());
    var clock = new PacedRequestsTest.VirtualClock();
    var monotonic = new AtomicLong();
    EntitlementLookup lookup =
        (scope, now) ->
            Optional.of(
                new EntitlementEvidence(
                    "synthetic-t12-visibility",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new AccessScope.PlannedRange(shape.windowStart(), shape.windowEnd()),
                    shape.windowStart(),
                    clock.instant().plusSeconds(3_000_000),
                    true));
    try (var stub = new StubMarketDataServer()) {
      shape.serve(stub);
      var composition =
          new TpM1AcquisitionComposition(
              root,
              pacing,
              scope -> Origin.LICENSED,
              lookup,
              id -> {},
              (metadata, gate, stagerClock) ->
                  new TimescaleM1Stager(
                      metadata,
                      DATABASE.writerSource(),
                      gate,
                      new DatabaseReadiness(DATABASE.writerSource(), D4DatabaseFixture.WRITER),
                      stagerClock),
              clock,
              (apiKey, pacingDirectory) ->
                  new MassiveHistoricalProvider(
                      stub.origin(),
                      apiKey,
                      new PacedRequests(
                          pacingDirectory,
                          clock,
                          millis -> {
                            clock.advance(millis);
                            monotonic.addAndGet(millis * 1_000_000L);
                          },
                          monotonic::get)),
              name ->
                  switch (name) {
                    case "MASSIVE_API_KEY" -> "secret-key-sentinel";
                    case "MARKET_DATA_DB_PASSWORD" -> "db-password-sentinel";
                    default -> null;
                  });
      var request =
          new TpM1Acquisition.Request(
              dataset,
              TpM1SyntheticFixtures.ACCOUNT,
              calendarFile,
              TpM1SyntheticFixtures.sha256Hex(calendarFile),
              shape.tradingDates(),
              shape.windowEnd().plusSeconds(600),
              clock.instant().plusSeconds(600),
              8,
              rightsReference);
      var purge =
          new PurgeEvidence(
              dataset,
              clock.instant(),
              Arrays.stream(PurgeInventory.Kind.values())
                  .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
                  .toList());
      var generation =
          new TpM1AggregateGeneration(
              new TimescaleAggregatePreparation(
                  DATABASE.writerSource(),
                  new DatabaseReadiness(DATABASE.writerSource(), D4DatabaseFixture.WRITER),
                  datasetAccess(dataset)));
      return new TpM1AcquisitionHost(composition, generation).collect(request, purge);
    }
  }

  /** Rebuilds the exact production inputs and reads SQL rows beside the independent reduction. */
  private PreparedInputs reconstruct(TpM1SyntheticFixtures.Shape shape, DatasetId dataset)
      throws Exception {
    Path calendarFile = dir.resolve(dataset.value()).resolve("calendar.yaml");
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(calendarFile, TpM1SyntheticFixtures.sha256Hex(calendarFile));
    TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, shape.tradingDates());
    List<CalendarDefinition> calendars =
        TpM1AggregateGeneration.hullDefinitions(
            calendar, bounds.startInclusive(), bounds.endExclusive());
    MarketDataMetadata metadata;
    List<MinuteBar> m1Rows;
    List<ControlledAggregateSql.Row> sqlRows;
    try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR)) {
      ControlledM1StageSql stageSql = new ControlledM1StageSql();
      ControlledM1StageSql.Evidence evidence = stageSql.evidence(connection, dataset.value());
      metadata = AggregatePayloads.metadataFromFrozen(evidence.metadataFrozenMetadata());
      m1Rows = stageSql.rows(connection, dataset.value());
      sqlRows = AggregateRowReader.read(connection, dataset.value());
    }
    BucketMapping mapping =
        CalendarBucketMapper.map(metadata, calendars, Map.of(), bounds.endExclusive());
    List<ReducedBucket> javaRows = ReferenceCandleReducer.reduce(mapping, m1Rows.stream());
    return new PreparedInputs(calendars, bounds, mapping, sqlRows, javaRows);
  }

  private record PreparedInputs(
      List<CalendarDefinition> calendars,
      TradingDateBounds.Result bounds,
      BucketMapping mapping,
      List<ControlledAggregateSql.Row> sqlRows,
      List<ReducedBucket> javaRows) {}

  private static SnapshotAccess datasetAccess(DatasetId dataset) {
    return new SnapshotAccess(
        id ->
            new AccessScope(
                Operation.STORE,
                id.value(),
                TpM1SyntheticFixtures.SOURCE,
                TpM1SyntheticFixtures.ACCOUNT,
                dataset.value(),
                null),
        (scope, decision) -> {},
        Clock.systemUTC());
  }

  private static ControlledAggregateSql.Row row(
      PreparedInputs prepared, MarketFrame frame, Instant bucketStart) {
    return prepared.sqlRows().stream()
        .filter(candidate ->
            candidate.frame.equals(frame.name()) && candidate.bucketStart.equals(bucketStart))
        .findFirst()
        .orElseThrow(() -> new AssertionError("missing " + frame + " row at " + bucketStart));
  }

  private static ReducedBucket javaRow(
      PreparedInputs prepared, MarketFrame frame, Instant bucketStart) {
    return prepared.javaRows().stream()
        .filter(bucket ->
            bucket.definition().key().frame() == frame
                && bucket.definition().key().start().equals(bucketStart))
        .findFirst()
        .orElseThrow(
            () -> new AssertionError("missing reduced " + frame + " bucket at " + bucketStart));
  }

  private static String attestationSql(DatasetId dataset, String column) {
    return "SELECT "
        + column
        + " FROM market_data.aggregate_attestation WHERE dataset_id = '"
        + dataset.value()
        + "'";
  }

  private static String scalar(String sql) throws SQLException {
    try (Connection connection = DATABASE.connectAs(D4DatabaseFixture.MIGRATOR);
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected exactly one row for " + sql);
      return rows.getString(1);
    }
  }
}
