package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagingResult;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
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

/**
 * Task 2.5 Step 5 (master-spec test T11): seven-frame SQL/Java aggregate parity on the TP-M1
 * acquisition path. A multi-session synthetic window runs through the full path to STAGED — which
 * now carries the {@code aggregateParityDigest} produced by the post-staging seam — and the
 * persisted SQL rows are then compared against an independently rebuilt Java reduction through the
 * same {@link AggregateParity} machinery production parity uses, plus hand-computed spot checks of
 * representative values. The H4 tests pin the America/New_York grid mechanism of master spec §4.4
 * (nominal anchors 2/6/10/14/18/22 local, DST-aware; a session clipped inside a cell marks the
 * bucket {@code truncated}) and the calendar-strict bucket edges around the 2026-11-01 fall-back
 * and the shortened-session pair. Every value is synthetic. Harness idioms mirror {@link
 * TpM1AcquisitionHostAggregateWiringTest}.
 */
class TpM1AggregateParityIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  /** Literal persisted by {@code TimescaleAggregatePreparation.SCHEMA_VERSION} on disk. */
  private static final String SCHEMA_VERSION = "d4-aggregate/v1";

  private static final List<MarketFrame> SEVEN_FRAMES =
      List.of(
          MarketFrame.M5,
          MarketFrame.M15,
          MarketFrame.M30,
          MarketFrame.H1,
          MarketFrame.H4,
          MarketFrame.D1,
          MarketFrame.W1);

  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path dir;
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

  @AfterAll
  static void stop() {
    DATABASE_SERVICE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  /**
   * T11 core: ten weekdays spanning the 2026-11-01 fall-back produce attestated seven-frame
   * aggregates whose SQL rows match the independent Java reducer on every compared field, and
   * optional totals stay null end-to-end when the vendor omits them.
   */
  @Test
  void allSevenFramesMatchJavaReducerExactly() throws Exception {
    var shape = rooted(TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10));
    Instant fallbackNoon = OffsetDateTime.parse("2026-11-01T12:00:00-05:00").toInstant();
    assertTrue(
        shape.windowStart().isBefore(fallbackNoon),
        () -> "hull must start before the switch: " + shape.windowStart());
    assertTrue(
        fallbackNoon.isBefore(shape.windowEnd()),
        () -> "hull must contain the 2026-11-01 switch: " + shape.windowEnd());

    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b01");
    var outcome = collect(shape, dataset, "rights-ref-t11-seven-frames", generationFor(dataset));
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    assertNotNull(outcome.staging(), "expected a staging result");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    String digest = outcome.aggregateParityDigest();
    assertNotNull(digest, "the seam must attach an aggregate parity digest");
    assertFalse(digest.isBlank(), "the attached parity digest must be non-blank");

    assertEquals(
        SCHEMA_VERSION,
        scalar(attestationSql(dataset, "schema_version")),
        "the attestation must carry the verified schema-version literal");
    assertEquals(
        digest,
        scalar(attestationSql(dataset, "parity_digest")),
        "the attached digest must equal the persisted attestation digest");

    var prepared = reconstruct(shape, dataset);
    // The same comparison machinery production parity uses: keys, exact OHLCV, nullable totals,
    // five coverage counters, quality, scheduled/actual edges, flags, and candle presence.
    AggregateParity.require(prepared.sqlRows(), prepared.javaRows());

    assertEquals(
        Set.of("M5", "M15", "M30", "H1", "H4", "D1", "W1"),
        prepared.sqlRows().stream().map(row -> row.frame).collect(Collectors.toSet()),
        "aggregate rows must cover exactly the seven higher frames");
    for (MarketFrame frame : SEVEN_FRAMES) {
      assertTrue(countOf(prepared, frame) > 0, () -> "expected rows for frame " + frame);
    }

    // Conservation: 10 sessions x 5 observed minutes land in exactly one bucket per frame, fully
    // observed with no gap, closure, or no-trade classification anywhere.
    assertEquals(
        350L,
        prepared.sqlRows().stream().mapToLong(row -> row.expectedTradingMinutes).sum(),
        "every session minute must be counted once per frame");
    assertEquals(350L, prepared.sqlRows().stream().mapToLong(row -> row.observedMinutes).sum());
    assertEquals(
        0L, prepared.sqlRows().stream().mapToLong(row -> row.verifiedNoTradeMinutes).sum());
    assertEquals(
        0L, prepared.sqlRows().stream().mapToLong(row -> row.scheduledClosureMinutes).sum());
    assertEquals(0L, prepared.sqlRows().stream().mapToLong(row -> row.unknownMinutes).sum());

    // Hand-computed spot checks on the tick-grid walk of the first session (bar indices 0..4).
    // Contract identity carries the provider's controlled composite spelling (root|venue|ticker|
    // last-trade-date, pinned in MassiveHistoricalProviderTest); SQL/Java agreement on it is
    // enforced by the parity comparison above, so pin the §4.4 no-cross-contract invariant here.
    var firstM5 = row(prepared, MarketFrame.M5, Instant.parse("2026-10-26T13:00:00Z"));
    assertEquals(
        1,
        prepared.sqlRows().stream().map(row -> row.contractId).distinct().count(),
        "aggregates must never mix contracts (§4.4)");
    assertEquals("MNQ", firstM5.root);
    assertEquals(LocalDate.parse("2026-10-26"), firstM5.tradingDate);
    assertEquals(LocalDate.parse("2026-10-26"), firstM5.weekMonday);
    assertDecimal("5030.00", firstM5.open);
    assertDecimal("5032.25", firstM5.high);
    assertDecimal("5029.75", firstM5.low);
    assertDecimal("5032.00", firstM5.close);
    assertEquals(Long.valueOf(510L), firstM5.volume);
    assertDecimal("25000033.75", firstM5.dollarVolume);
    assertEquals(Long.valueOf(15L), firstM5.tradeCount);
    assertEquals("COMPLETE", firstM5.quality);
    assertFalse(firstM5.truncated);
    assertFalse(firstM5.partialRange);
    assertTrue(firstM5.hasCandle);
    assertEquals(Instant.parse("2026-10-26T13:00:00Z"), firstM5.scheduledStart);
    assertEquals(Instant.parse("2026-10-26T13:05:00Z"), firstM5.scheduledEnd);
    assertEquals(Instant.parse("2026-10-26T13:05:00Z"), firstM5.actualEnd);
    assertEquals(firstM5.actualEnd, firstM5.barEnd);
    assertEquals(firstM5.actualEnd, firstM5.availability);
    assertEquals(5L, firstM5.expectedTradingMinutes);
    assertEquals(5L, firstM5.observedMinutes);
    assertEquals(0L, firstM5.verifiedNoTradeMinutes);
    assertEquals(0L, firstM5.scheduledClosureMinutes);
    assertEquals(0L, firstM5.unknownMinutes);

    // Friday-before and Monday-after renderings of the same 09:00 wall clock pin the DST shift:
    // EDT 09:00 is 13:00Z, EST 09:00 is 14:00Z, and both intraday buckets clip their grid cell.
    var h1Friday = row(prepared, MarketFrame.H1, Instant.parse("2026-10-30T13:00:00Z"));
    assertEquals(LocalDate.parse("2026-10-30"), h1Friday.tradingDate);
    assertEquals(LocalDate.parse("2026-10-26"), h1Friday.weekMonday);
    assertEquals(Instant.parse("2026-10-30T13:00:00Z"), h1Friday.scheduledStart);
    // scheduled edges carry the natural session-clipped window; the clipped grid cell surfaces
    // through the truncated flag (pinned exhaustively in the H4 grid test).
    assertEquals(Instant.parse("2026-10-30T13:05:00Z"), h1Friday.scheduledEnd);
    assertEquals(Instant.parse("2026-10-30T13:05:00Z"), h1Friday.actualEnd);
    assertDecimal("5040.00", h1Friday.open);
    assertDecimal("5042.25", h1Friday.high);
    assertDecimal("5039.75", h1Friday.low);
    assertDecimal("5042.00", h1Friday.close);
    assertEquals(Long.valueOf(610L), h1Friday.volume);
    assertEquals("TRUNCATED", h1Friday.quality);
    assertTrue(h1Friday.truncated);

    var h1Monday = row(prepared, MarketFrame.H1, Instant.parse("2026-11-02T14:00:00Z"));
    assertEquals(LocalDate.parse("2026-11-02"), h1Monday.tradingDate);
    assertEquals(LocalDate.parse("2026-11-02"), h1Monday.weekMonday);
    assertTrue(h1Monday.truncated);
    assertEquals("TRUNCATED", h1Monday.quality);

    // The final daily bucket and both weekly buckets carry their actual trading-session identity.
    var lastD1 = row(prepared, MarketFrame.D1, Instant.parse("2026-11-06T14:00:00Z"));
    assertEquals(LocalDate.parse("2026-11-06"), lastD1.tradingDate);
    assertEquals(LocalDate.parse("2026-11-02"), lastD1.weekMonday);
    assertEquals(Instant.parse("2026-11-06T14:05:00Z"), lastD1.actualEnd);
    assertEquals(5L, lastD1.expectedTradingMinutes);
    assertEquals(5L, lastD1.observedMinutes);
    assertEquals("COMPLETE", lastD1.quality);
    assertFalse(lastD1.truncated);

    List<ControlledAggregateSql.Row> weeks =
        prepared.sqlRows().stream().filter(row -> row.frame.equals("W1")).toList();
    assertEquals(2, weeks.size(), "the window spans exactly two ISO weeks");
    assertEquals(
        Set.of(LocalDate.parse("2026-10-26"), LocalDate.parse("2026-11-02")),
        weeks.stream().map(row -> row.weekMonday).collect(Collectors.toSet()));
    var firstWeek = row(prepared, MarketFrame.W1, Instant.parse("2026-10-26T13:00:00Z"));
    assertEquals(LocalDate.parse("2026-10-26"), firstWeek.tradingDate);
    assertEquals(Instant.parse("2026-10-30T13:05:00Z"), firstWeek.scheduledEnd);
    assertEquals(25L, firstWeek.expectedTradingMinutes);
    assertEquals(25L, firstWeek.observedMinutes);
    assertEquals("COMPLETE", firstWeek.quality);
    var secondWeek = row(prepared, MarketFrame.W1, Instant.parse("2026-11-02T14:00:00Z"));
    assertEquals(Instant.parse("2026-11-06T14:05:00Z"), secondWeek.scheduledEnd);
    assertEquals(25L, secondWeek.expectedTradingMinutes);
    assertEquals(25L, secondWeek.observedMinutes);

    // Optional totals remain null when completeness is unknown: a stripped-total variant of the
    // same window keeps null through staging, aggregation, and readback (never defaults to zero).
    var nullTotals = TpM1SyntheticFixtures.withoutTotals(shape);
    var nullDataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b02");
    var nullOutcome =
        collect(nullTotals, nullDataset, "rights-ref-t11-null-totals", generationFor(nullDataset));
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        nullOutcome.state(),
        () -> nullOutcome.category() + " " + nullOutcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, nullOutcome.category());
    var nullPrepared = reconstruct(nullTotals, nullDataset);
    AggregateParity.require(nullPrepared.sqlRows(), nullPrepared.javaRows());
    assertTrue(
        nullPrepared.sqlRows().stream().allMatch(row -> row.hasCandle),
        "every bucket of a fully observed window carries a candle");
    for (ControlledAggregateSql.Row nullRow : nullPrepared.sqlRows()) {
      assertNull(
          nullRow.dollarVolume,
          () -> "dollar volume must stay null when completeness is unknown: " + nullRow.frame);
      assertNull(
          nullRow.tradeCount,
          () -> "trade count must stay null when completeness is unknown: " + nullRow.frame);
    }
    assertTrue(
        nullPrepared.javaRows().stream()
            .anyMatch(
                bucket -> bucket.bar().isPresent() && bucket.bar().get().dollarVolume() == null),
        "the Java side must carry null optional totals too");
  }

  /**
   * Master spec §4.4 grid mechanism: every H4 scheduled range lives inside one consecutive cell of
   * the independently recomputed America/New_York {02,06,10,14,18,22} boundary grid (DST-aware),
   * {@code truncated} pins exactly the cells a session clips, the fall-back day stretches the
   * nominal 22–02 cell to five real hours, and the trailing clipped bucket reproduces the spec's
   * "14–17 (last truncated)" polarity beside the one un-truncated full-cell bucket.
   */
  @Test
  void h4BucketsAnchorToNyEighteenHourGridWithLastTruncated() throws Exception {
    var shape = rooted(TpM1SyntheticFixtures.h4GridMechanismWindow());
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b03");
    var outcome = collect(shape, dataset, "rights-ref-t11-h4-grid", generationFor(dataset));
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    var prepared = reconstruct(shape, dataset);
    AggregateParity.require(prepared.sqlRows(), prepared.javaRows());

    NavigableSet<Instant> boundaries =
        nyH4Boundaries(prepared.bounds().startInclusive(), prepared.bounds().endExclusive());
    List<Definition> h4 = definitionsOf(prepared.mapping(), MarketFrame.H4);
    assertFalse(h4.isEmpty(), "the fixture window must produce H4 buckets");
    Set<Instant> cells = new TreeSet<>();
    for (Definition definition : h4) {
      Instant cellStart = boundaries.floor(definition.scheduledStart());
      assertNotNull(
          cellStart,
          () ->
              "H4 scheduled start outside the recomputed NY grid: " + definition.scheduledStart());
      Instant cellEnd = boundaries.higher(cellStart);
      assertNotNull(cellEnd, "the grid must extend past every H4 scheduled start");
      cells.add(cellStart);
      assertTrue(
          !definition.scheduledEnd().isAfter(cellEnd),
          () -> "H4 bucket crosses its grid cell: " + definition.key());
      boolean fullCell =
          definition.scheduledStart().equals(cellStart)
              && definition.scheduledEnd().equals(cellEnd);
      assertTrue(
          definition.truncated() == !fullCell,
          () -> "truncated must pin cell clipping, not wall time: " + definition.key());
    }
    assertTrue(
        cells.size() >= 2,
        () -> "the window must exercise at least two distinct H4 windows, got " + cells.size());

    // Every session minute lands in exactly one H4 bucket: 240+120+60+60+5+4 fixture minutes.
    assertEquals(
        489L,
        prepared.sqlRows().stream()
            .filter(row -> row.frame.equals("H4"))
            .mapToLong(row -> row.expectedTradingMinutes)
            .sum());

    // The fall-back day stretches the nominal 22–02 cell (Oct 31 22:00 EDT → Nov 1 02:00 EST)
    // to five real hours, and both repeated-hour H4 buckets live inside that one stretched cell.
    Instant stretchedStart = Instant.parse("2026-11-01T02:00:00Z");
    assertTrue(boundaries.contains(stretchedStart), "the pre-switch anchor must exist");
    Instant stretchedEnd = boundaries.higher(stretchedStart);
    assertEquals(
        Instant.parse("2026-11-01T07:00:00Z"),
        stretchedEnd,
        "02:00 local exists only as EST on the fall-back day");
    assertEquals(Duration.ofHours(5), Duration.between(stretchedStart, stretchedEnd));
    List<Definition> fallbackDay =
        h4.stream()
            .filter(definition -> definition.tradingDate().equals(LocalDate.parse("2026-11-01")))
            .toList();
    assertEquals(2, fallbackDay.size(), "each repeated-hour occurrence clips the stretched cell");
    assertEquals(
        Set.of(Instant.parse("2026-11-01T05:00:00Z"), Instant.parse("2026-11-01T06:00:00Z")),
        fallbackDay.stream()
            .map(definition -> definition.key().start())
            .collect(Collectors.toSet()));
    for (Definition definition : fallbackDay) {
      assertTrue(
          !definition.scheduledStart().isBefore(stretchedStart)
              && !definition.scheduledEnd().isAfter(stretchedEnd),
          () -> "repeated-hour bucket escapes the stretched cell: " + definition.key());
      assertTrue(definition.truncated(), "a mid-cell clip stays truncated: " + definition.key());
    }

    // The trailing clipped bucket — the spec's "14–17 (last truncated)" mechanism at fixture
    // scale: scheduled 14:00–16:00 EDT inside the 14:00–18:00 cell, flagged truncated.
    var tail = row(prepared, MarketFrame.H4, Instant.parse("2026-10-28T18:00:00Z"));
    assertTrue(tail.truncated, "the trailing bucket clipped by the session end must truncate");
    assertEquals("TRUNCATED", tail.quality);
    assertEquals(Instant.parse("2026-10-28T18:00:00Z"), tail.scheduledStart);
    assertEquals(Instant.parse("2026-10-28T20:00:00Z"), tail.scheduledEnd);
    assertEquals(Instant.parse("2026-10-28T20:00:00Z"), tail.actualEnd);
    assertEquals(120L, tail.expectedTradingMinutes);
    assertEquals(120L, tail.observedMinutes);
    assertDecimal("5150.00", tail.open);
    assertDecimal("5209.75", tail.high);
    assertDecimal("5149.75", tail.low);
    assertDecimal("5209.50", tail.close);
    assertEquals(Long.valueOf(47940L), tail.volume);

    // Contrast: the interval filling the 06:00–10:00 cell exactly is NOT truncated, sits
    // COMPLETE, and both scheduled edges land precisely on recomputed grid boundaries.
    var filled = row(prepared, MarketFrame.H4, Instant.parse("2026-10-28T10:00:00Z"));
    assertFalse(filled.truncated, "a cell filled exactly must not truncate");
    assertEquals("COMPLETE", filled.quality);
    assertEquals(Instant.parse("2026-10-28T10:00:00Z"), filled.scheduledStart);
    assertEquals(Instant.parse("2026-10-28T14:00:00Z"), filled.scheduledEnd);
    assertTrue(boundaries.contains(filled.scheduledStart));
    assertTrue(boundaries.contains(filled.scheduledEnd));
    assertEquals(240L, filled.expectedTradingMinutes);
    assertEquals(240L, filled.observedMinutes);
    assertDecimal("5030.00", filled.open);
    assertDecimal("5149.75", filled.high);
    assertDecimal("5029.75", filled.low);
    assertDecimal("5149.50", filled.close);
    assertEquals(Long.valueOf(52680L), filled.volume);

    // Both repeated-hour buckets reduce their own occurrence exactly (tick-grid walk, indices
    // 360..419 EDT and 420..479 EST).
    var firstOccurrence = row(prepared, MarketFrame.H4, Instant.parse("2026-11-01T05:00:00Z"));
    assertEquals(LocalDate.parse("2026-11-01"), firstOccurrence.tradingDate);
    assertEquals(LocalDate.parse("2026-10-26"), firstOccurrence.weekMonday);
    assertEquals(60L, firstOccurrence.expectedTradingMinutes);
    assertEquals(60L, firstOccurrence.observedMinutes);
    assertDecimal("5210.00", firstOccurrence.open);
    assertDecimal("5239.75", firstOccurrence.high);
    assertDecimal("5209.75", firstOccurrence.low);
    assertDecimal("5239.50", firstOccurrence.close);
    assertEquals(Long.valueOf(29370L), firstOccurrence.volume);
    var secondOccurrence = row(prepared, MarketFrame.H4, Instant.parse("2026-11-01T06:00:00Z"));
    assertEquals(60L, secondOccurrence.expectedTradingMinutes);
    assertDecimal("5240.00", secondOccurrence.open);
    assertDecimal("5269.75", secondOccurrence.high);
    assertDecimal("5239.75", secondOccurrence.low);
    assertDecimal("5269.50", secondOccurrence.close);
    assertEquals(Long.valueOf(32970L), secondOccurrence.volume);
  }

  /**
   * Bucket membership strictly follows the pinned calendar: the hull-enriched structure tiles every
   * touched date with exactly one Day (four eligible sessions, the rest closed-only); intraday
   * memberships are trading-segment minutes of their bucket's own trading date; daily and weekly
   * buckets stay inside their trading date / ISO week, accounting an internal midday gap as
   * scheduled closure rather than observed data or an unknown gap; no bucket joins the separated
   * eligible runs; the fall-back instant splits the intraday H4 buckets along segment edges while
   * the daily bucket legitimately spans both occurrences; and the shortened session contributes
   * exactly its observed minutes with nothing fabricated.
   */
  @Test
  void dstAndShortenedSessionsKeepBucketEdgesOnCalendar() throws Exception {
    var shape = rooted(TpM1SyntheticFixtures.h4GridMechanismWindow());
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b04");
    var outcome = collect(shape, dataset, "rights-ref-t11-calendar-edges", generationFor(dataset));
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    var prepared = reconstruct(shape, dataset);
    AggregateParity.require(prepared.sqlRows(), prepared.javaRows());

    // Enriched day structure: one Day per hull date, contiguous from the hull start through the
    // closed-through day; only the four declared sessions carry trading segments.
    List<Day> days = prepared.calendars().getFirst().days();
    Set<LocalDate> dates = days.stream().map(Day::tradingDate).collect(Collectors.toSet());
    assertEquals(days.size(), dates.size(), "exactly one Day per hull date");
    LocalDate hullStart = prepared.bounds().startInclusive().atZone(NEW_YORK).toLocalDate();
    assertTrue(dates.contains(hullStart), "the hull start date must be tiled");
    LocalDate cursor = hullStart;
    while (cursor
        .plusDays(1)
        .atStartOfDay(NEW_YORK)
        .toInstant()
        .isBefore(prepared.bounds().endExclusive())) {
      cursor = cursor.plusDays(1);
    }
    assertTrue(dates.contains(cursor), "the last touchable date must be tiled");
    Set<LocalDate> eligible =
        days.stream()
            .filter(day -> !day.tradingSegments().isEmpty())
            .map(Day::tradingDate)
            .collect(Collectors.toSet());
    assertEquals(
        Set.of(
            LocalDate.parse("2026-10-28"),
            LocalDate.parse("2026-11-01"),
            LocalDate.parse("2026-11-25"),
            LocalDate.parse("2026-11-26")),
        eligible,
        "only declared sessions may carry trading segments");
    assertTrue(days.size() > eligible.size(), "closed-only days must tile the ineligible gaps");

    // Frozen-schedule fidelity on the enriched days (segments interior to the hull, unclipped).
    assertEquals(
        List.of(
            new PlannedRange(
                instant("2026-10-28T06:00:00-04:00"), instant("2026-10-28T10:00:00-04:00")),
            new PlannedRange(
                instant("2026-10-28T14:00:00-04:00"), instant("2026-10-28T16:00:00-04:00"))),
        dayOf(days, LocalDate.parse("2026-10-28")).tradingSegments());
    assertEquals(
        List.of(
            new PlannedRange(
                instant("2026-11-01T01:00:00-04:00"), instant("2026-11-01T02:00:00-04:00")),
            new PlannedRange(
                instant("2026-11-01T01:00:00-05:00"), instant("2026-11-01T02:00:00-05:00"))),
        dayOf(days, LocalDate.parse("2026-11-01")).tradingSegments());
    assertEquals(
        List.of(
            new PlannedRange(
                instant("2026-11-25T09:00:00-05:00"), instant("2026-11-25T09:05:00-05:00"))),
        dayOf(days, LocalDate.parse("2026-11-25")).tradingSegments());
    assertEquals(
        List.of(
            new PlannedRange(
                instant("2026-11-26T09:00:00-05:00"), instant("2026-11-26T09:04:00-05:00"))),
        dayOf(days, LocalDate.parse("2026-11-26")).tradingSegments());

    // Membership strictness: intraday frames admit only trading-segment minutes of their own
    // trading date; daily/weekly buckets may also span same-day closed minutes (accounted as
    // closures) but never leave their trading date / ISO week, so minutes of the ineligible
    // 2026-10-29..11-24 gaps cannot join any bucket.
    Map<Instant, LocalDate> tradingMinute = calendarMinuteIndex(prepared.calendars(), true);
    Map<Instant, LocalDate> dayMinute = calendarMinuteIndex(prepared.calendars(), false);
    Map<Key, Definition> byKey = new HashMap<>();
    for (Definition definition : prepared.mapping().definitions()) {
      byKey.put(definition.key(), definition);
    }
    Map<Key, List<Instant>> minutesByBucket = new HashMap<>();
    for (Membership membership : prepared.mapping().memberships()) {
      minutesByBucket
          .computeIfAbsent(membership.bucket(), key -> new ArrayList<>())
          .add(membership.minuteStart());
      MarketFrame frame = membership.bucket().frame();
      if (!SEVEN_FRAMES.contains(frame)) {
        continue;
      }
      boolean dayWindowFrame = frame == MarketFrame.D1 || frame == MarketFrame.W1;
      LocalDate minuteDate =
          (dayWindowFrame ? dayMinute : tradingMinute).get(membership.minuteStart());
      assertNotNull(
          minuteDate,
          () ->
              "aggregate membership outside its dated calendar segments: "
                  + membership.minuteStart());
      Definition definition = byKey.get(membership.bucket());
      assertNotNull(definition, "membership without a definition: " + membership.bucket());
      if (frame == MarketFrame.W1) {
        assertTrue(
            !minuteDate.isBefore(definition.weekMonday())
                && minuteDate.isBefore(definition.weekMonday().plusDays(7)),
            () -> "W1 bucket spans weeks: " + membership);
      } else {
        assertEquals(
            definition.tradingDate(),
            minuteDate,
            () -> "bucket membership resolves outside its trading date: " + membership);
      }
    }
    assertTrue(
        prepared.sqlRows().stream().noneMatch(row -> row.partialRange),
        "a fully covered hull must not mark partial-range buckets");

    // Weekly buckets never join non-consecutive eligible runs: exactly the two declared weeks,
    // each confined to its own eligible session pair.
    List<Definition> weeks = definitionsOf(prepared.mapping(), MarketFrame.W1);
    assertEquals(2, weeks.size(), "the window spans exactly two ISO weeks");
    for (Definition week : weeks) {
      Set<LocalDate> weekDates =
          minutesByBucket.getOrDefault(week.key(), List.of()).stream()
              .map(dayMinute::get)
              .collect(Collectors.toSet());
      if (week.weekMonday().equals(LocalDate.parse("2026-10-26"))) {
        assertEquals(
            Set.of(LocalDate.parse("2026-10-28"), LocalDate.parse("2026-11-01")), weekDates);
      } else {
        assertEquals(LocalDate.parse("2026-11-23"), week.weekMonday(), "unexpected week anchor");
        assertEquals(
            Set.of(LocalDate.parse("2026-11-25"), LocalDate.parse("2026-11-26")), weekDates);
      }
    }

    // The fall-back instant (2026-11-01T06:00Z, 02:00 EDT → 01:00 EST) splits the intraday H4
    // buckets along calendar-segment edges, while the daily bucket legitimately spans both
    // occurrences of the repeated hour as one trading day.
    Instant fallback = Instant.parse("2026-11-01T06:00:00Z");
    List<Definition> fallbackDayH4 =
        definitionsOf(prepared.mapping(), MarketFrame.H4).stream()
            .filter(definition -> definition.tradingDate().equals(LocalDate.parse("2026-11-01")))
            .toList();
    assertEquals(2, fallbackDayH4.size());
    for (Definition definition : fallbackDayH4) {
      List<Instant> minutes = minutesByBucket.get(definition.key());
      assertNotNull(minutes);
      boolean allBefore = minutes.stream().allMatch(minute -> minute.isBefore(fallback));
      boolean allAfter = minutes.stream().allMatch(minute -> !minute.isBefore(fallback));
      assertTrue(
          allBefore || allAfter,
          () -> "intraday bucket straddles the fall-back instant: " + definition.key());
    }
    var fallbackD1 = row(prepared, MarketFrame.D1, Instant.parse("2026-11-01T05:00:00Z"));
    assertEquals(120L, fallbackD1.expectedTradingMinutes);
    assertEquals(120L, fallbackD1.observedMinutes);
    assertEquals("COMPLETE", fallbackD1.quality);
    assertFalse(fallbackD1.truncated);

    // A session day declaring two intervals accounts its midday gap as scheduled closure inside
    // the daily bucket: contiguous 10:00Z→20:00Z window, 360 observed trading minutes, 240
    // closure minutes, nothing unknown, nothing fabricated. Quality degrades on unknown gaps
    // only, so the fully explained day stays COMPLETE.
    var gappedDay = row(prepared, MarketFrame.D1, Instant.parse("2026-10-28T10:00:00Z"));
    assertEquals(Instant.parse("2026-10-28T20:00:00Z"), gappedDay.scheduledEnd);
    assertEquals(600L, gappedDay.expectedTradingMinutes);
    assertEquals(360L, gappedDay.observedMinutes);
    assertEquals(240L, gappedDay.scheduledClosureMinutes);
    assertEquals(0L, gappedDay.unknownMinutes);
    assertEquals(0L, gappedDay.verifiedNoTradeMinutes);
    assertEquals("COMPLETE", gappedDay.quality);
    assertDecimal("5209.50", gappedDay.close);
    assertEquals(Long.valueOf(100620L), gappedDay.volume);

    // Shortened-session edge: the Thursday-shorter session contributes exactly its four observed
    // minutes (nothing fabricated, no truncation on the daily frame) beside the normal five.
    var normalDay = row(prepared, MarketFrame.D1, Instant.parse("2026-11-25T14:00:00Z"));
    assertEquals(5L, normalDay.expectedTradingMinutes);
    assertEquals(5L, normalDay.observedMinutes);
    assertEquals("COMPLETE", normalDay.quality);
    var shortDay = row(prepared, MarketFrame.D1, Instant.parse("2026-11-26T14:00:00Z"));
    assertEquals(4L, shortDay.expectedTradingMinutes);
    assertEquals(4L, shortDay.observedMinutes);
    assertEquals("COMPLETE", shortDay.quality);
    assertFalse(shortDay.truncated);
    var shortH4 = row(prepared, MarketFrame.H4, Instant.parse("2026-11-26T14:00:00Z"));
    assertTrue(shortH4.truncated, "the micro session still clips its H4 cell");
    assertEquals(4L, shortH4.expectedTradingMinutes);
    assertEquals(4L, shortH4.observedMinutes);

    // Conservation over the enriched calendar: each of the 489 trading minutes lands in exactly
    // one bucket per intraday frame (5 x 489) plus once each in the daily and weekly frames; the
    // 240-minute midday closure is accounted twice more (daily + weekly) and nothing is
    // unexplained.
    assertEquals(
        3903L, prepared.sqlRows().stream().mapToLong(row -> row.expectedTradingMinutes).sum());
    assertEquals(3423L, prepared.sqlRows().stream().mapToLong(row -> row.observedMinutes).sum());
    assertEquals(
        480L, prepared.sqlRows().stream().mapToLong(row -> row.scheduledClosureMinutes).sum());
    assertEquals(
        0L, prepared.sqlRows().stream().mapToLong(row -> row.verifiedNoTradeMinutes).sum());
    assertEquals(0L, prepared.sqlRows().stream().mapToLong(row -> row.unknownMinutes).sum());
  }

  /**
   * Idempotent regeneration: a second preparation attempt over the same staged dataset returns the
   * STORED attestation digest without re-preparing — proven by wiring a preparation whose readback
   * corruptor would explode if the preparation path ran at all.
   */
  @Test
  void idempotentRegenerationReturnsSameParityDigest() throws Exception {
    var shape = rooted(TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b05");
    var outcome = collect(shape, dataset, "rights-ref-t11-idempotent", generationFor(dataset));
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    String stored = outcome.aggregateParityDigest();
    assertNotNull(stored, "the first preparation must attest");
    assertFalse(stored.isBlank());

    Path calendarFile = dir.resolve(dataset.value()).resolve("calendar.yaml");
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(calendarFile, TpM1SyntheticFixtures.sha256Hex(calendarFile));
    TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, shape.tradingDates());
    var guarded =
        new TpM1AggregateGeneration(
            new TimescaleAggregatePreparation(
                writerSource(),
                new DatabaseReadiness(writerSource(), WRITER),
                datasetAccess(dataset),
                rows -> {
                  throw new IllegalStateException(
                      "aggregate preparation re-ran despite the matching attestation");
                }));
    String again =
        guarded.generate(
            outcome.staging().staged(), calendar, bounds.startInclusive(), bounds.endExclusive());
    assertEquals(stored, again, "a second preparation must return the stored attestation digest");
    assertEquals(
        stored,
        scalar(attestationSql(dataset, "parity_digest")),
        "the persisted attestation digest must be unchanged");
  }

  /**
   * Task 2.5 Step 6 rollback atomicity (Review Focus 5): a forced SQL↔Java parity mismatch rolls
   * back every preparation row and leaves the committed M1 generation STAGED — a failed preparation
   * never leaves partial aggregate state behind. The dataset is staged through the host with an
   * absent generator (the fail-closed non-writer rejection pinned in {@link
   * TpM1AcquisitionHostAggregateWiringTest}), so staging commits while no attestation exists; the
   * mismatch is then forced through the package-visible corrupting-constructor seam (the readback
   * perturbation {@code idempotentRegenerationReturnsSameParityDigest} guards with) on a direct
   * {@code generate()} call, which surfaces {@link AggregatePreparationErrors#parityMismatch()}
   * unchanged. Afterwards all five preparation tables hold zero rows for the dataset — the required
   * candle_aggregate and aggregate_attestation counts plus calendar_definition, bucket_definition,
   * and bucket_membership, the same sweep {@code
   * TimescaleAggregatePreparationTest.parityFailureRollsBackEveryPreparationRow} uses — while the
   * M1 generation remains STAGED.
   */
  @Test
  void parityMismatchRollsBackEveryPreparationRow() throws Exception {
    var shape = rooted(TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000b06");
    var outcome = collect(shape, dataset, "rights-ref-t11-rollback", null);
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals(TpM1AggregateParitySeam.AGGREGATE_PARITY_INVALID, outcome.category());
    assertNotNull(outcome.staging(), "the fail-closed rejection must retain staging evidence");
    assertEquals(StagingResult.Status.STAGED, outcome.staging().status());
    assertNotNull(outcome.staging().staged(), "the staged dataset reference must be retained");

    UnaryOperator<List<ControlledAggregateSql.Row>> observedMinutesCorruptor =
        rows -> {
          List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
          ControlledAggregateSql.Row row = new ControlledAggregateSql.Row(changed.getFirst());
          row.observedMinutes = row.observedMinutes + 1;
          changed.set(0, row);
          return changed;
        };
    var guarded =
        new TpM1AggregateGeneration(
            new TimescaleAggregatePreparation(
                writerSource(),
                new DatabaseReadiness(writerSource(), WRITER),
                datasetAccess(dataset),
                observedMinutesCorruptor));
    Path calendarFile = dir.resolve(dataset.value()).resolve("calendar.yaml");
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(calendarFile, TpM1SyntheticFixtures.sha256Hex(calendarFile));
    TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, shape.tradingDates());

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                guarded.generate(
                    outcome.staging().staged(),
                    calendar,
                    bounds.startInclusive(),
                    bounds.endExclusive()));
    SnapshotException expected = AggregatePreparationErrors.parityMismatch();
    assertEquals(expected.category(), failure.category());
    assertEquals(expected.getMessage(), failure.getMessage());

    for (String table :
        List.of(
            "calendar_definition",
            "bucket_definition",
            "bucket_membership",
            "candle_aggregate",
            "aggregate_attestation")) {
      assertEquals(
          0L,
          Long.parseLong(
              scalar(
                  "SELECT count(*) FROM market_data."
                      + table
                      + " WHERE dataset_id = '"
                      + dataset.value()
                      + "'")),
          () -> "the rolled-back preparation must remove every " + table + " row");
    }
    assertEquals(
        1L,
        Long.parseLong(
            scalar(
                "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = '"
                    + dataset.value()
                    + "' AND state = 'STAGED'")),
        "the M1 generation must remain STAGED after the rolled-back preparation");
  }

  /**
   * Task 2.5 Step 6 cross-contract mixing ban (§4.4 "never aggregate across contracts"; Review
   * Focus 4), regression-paired with {@code
   * CalendarBucketMapperTest.mapsAllSevenAggregateFramesWithoutCrossContractMixing}.
   *
   * <p>Host-scope finding: the TP-M1 acquisition path is single-contract by design — {@link
   * TpM1Acquisition.Request} carries no symbol or ticker field, {@code TpM1AcquisitionHost} pins
   * {@code TICKER = "MNQZ6"}, and the synthetic stub serves exactly one contract — so a second
   * contract cannot enter through the host (the staged dataset's single identity is already
   * asserted in {@link #allSevenFramesMatchJavaReducerExactly}). The most faithful reachable
   * surface for a second contract is therefore the mapper/reduction layer production preparation
   * calls internally ({@link CalendarBucketMapper#map} + {@link ReferenceCandleReducer#reduce}),
   * exercised here with two same-root synthetic identities over overlapping coverage windows, the
   * way the regression pair feeds multiple contracts.
   *
   * <p>Pin: bucket-definition and membership keys carry the contract identity inside the key
   * itself; memberships stay inside their own contract's coverage window around an overlapping
   * pair; every reduced bucket's close stays in its supplying contract's price band across all
   * frames; and daily-frame reduction conserves each contract's supplied volume exactly — no minute
   * of the second contract (MNQH7) lands in a first-contract (MNQZ6) bucket or aggregate or vice
   * versa, while the overlap zone proves both contracts map their own buckets over shared instants.
   */
  @Test
  void noCrossContractMixing() {
    String front = TpM1SyntheticFixtures.TICKER; // MNQZ6 — the TP-M1 fixture identity
    String second = "MNQH7"; // invented next-quarter identity on the same root
    Instant dayStart = Instant.parse("2026-12-18T14:30:00Z");
    Instant dayEnd = Instant.parse("2026-12-18T14:37:00Z");
    Instant frontWindowEnd = Instant.parse("2026-12-18T14:35:00Z");
    Instant secondWindowStart = Instant.parse("2026-12-18T14:32:00Z");
    Day day =
        new Day(
            LocalDate.parse("2026-12-18"), List.of(new PlannedRange(dayStart, dayEnd)), List.of());
    String digest =
        CalendarDefinition.computeDigest(
            TpM1SyntheticFixtures.ROOT,
            TpM1SyntheticFixtures.CALENDAR_VERSION,
            NEW_YORK,
            List.of(day));
    var calendar =
        new CalendarDefinition(
            TpM1SyntheticFixtures.ROOT,
            TpM1SyntheticFixtures.CALENDAR_VERSION,
            digest,
            NEW_YORK,
            List.of(day));
    var metadata =
        new MarketDataMetadata(
            TpM1SyntheticFixtures.SOURCE,
            List.of(
                new ContractTick(
                    TpM1SyntheticFixtures.ROOT,
                    TpM1SyntheticFixtures.VENUE,
                    front,
                    front,
                    new BigDecimal("0.25")),
                new ContractTick(
                    TpM1SyntheticFixtures.ROOT,
                    TpM1SyntheticFixtures.VENUE,
                    second,
                    second,
                    new BigDecimal("0.25"))),
            List.of(
                new CoverageWindow(front, dayStart, frontWindowEnd),
                new CoverageWindow(second, secondWindowStart, dayEnd)),
            new MarketDataMetadata.ScheduleVersion(
                TpM1SyntheticFixtures.CALENDAR_VERSION, dayStart, dayEnd),
            List.of(),
            Map.of(),
            new MarketDataMetadata.Rights(
                "rights-ref-t11-mixing",
                TpM1SyntheticFixtures.SOURCE,
                TpM1SyntheticFixtures.ACCOUNT));

    BucketMapping mapping = CalendarBucketMapper.map(metadata, List.of(calendar), Map.of(), dayEnd);

    // Definitions partition strictly by the declared identities: both contracts map their own
    // buckets, and no third or fabricated contract identity appears anywhere in the mapping.
    assertEquals(
        Set.of(front, second),
        mapping.definitions().stream()
            .map(definition -> definition.key().contractId())
            .collect(Collectors.toSet()),
        "both declared contracts must map separately and nothing else");
    assertTrue(
        mapping.definitions().stream()
            .allMatch(definition -> definition.root().equals(TpM1SyntheticFixtures.ROOT)),
        "every definition must resolve under the shared contract root");

    // Membership separation around the overlapping windows: front-only minutes [14:30,14:32)
    // never key under the second contract, second-only minutes [14:35,14:37) never key under the
    // front contract, and the overlap [14:32,14:35) maps into each contract's own buckets.
    for (Membership membership : mapping.memberships()) {
      if (membership.bucket().contractId().equals(front)) {
        assertTrue(
            membership.minuteStart().isBefore(frontWindowEnd),
            () -> "front bucket holds a minute outside its window: " + membership);
      } else {
        assertTrue(
            !membership.minuteStart().isBefore(secondWindowStart),
            () -> "second bucket holds a minute outside its window: " + membership);
      }
    }
    for (String contract : List.of(front, second)) {
      assertTrue(
          mapping.memberships().stream()
              .anyMatch(membership ->
                  membership.bucket().contractId().equals(contract)
                      && !membership.minuteStart().isBefore(secondWindowStart)
                      && membership.minuteStart().isBefore(frontWindowEnd)),
          () -> "the overlap zone must map for contract " + contract);
    }

    // Reduction separation: disjoint price bands (front near 5030, second near 9000) prove no
    // cross-contract OHLCV contamination in any frame, and daily-frame conservation pins the
    // arithmetic: the reducer emits one bucket per frame, and every supplied minute lands in
    // exactly one D1 bucket of its own contract, so the daily total equals the supplied volume
    // exactly — a leaked minute would inflate the receiving contract's daily bar.
    List<MinuteBar> bars = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      bars.add(
          mixingBar(front, dayStart.plusSeconds(60L * index), 5030 + index * 0.50, 100 + index));
      bars.add(
          mixingBar(
              second,
              secondWindowStart.plusSeconds(60L * index),
              9000 + index * 0.50,
              900 + index));
    }
    List<ReducedBucket> reduced = ReferenceCandleReducer.reduce(mapping, bars.stream());
    for (String contract : List.of(front, second)) {
      long supplied =
          bars.stream()
              .filter(bar -> bar.contractId().equals(contract))
              .mapToLong(MinuteBar::volume)
              .sum();
      long dailyVolume =
          reduced.stream()
              .filter(bucket -> bucket.definition().key().frame() == MarketFrame.D1)
              .filter(bucket -> bucket.definition().key().contractId().equals(contract))
              .mapToLong(bucket -> bucket.bar().map(BucketBar::volume).orElse(0L))
              .sum();
      assertEquals(
          supplied,
          dailyVolume,
          () -> "the daily aggregate must conserve exactly one contract's volume for " + contract);
    }
    for (ReducedBucket bucket : reduced) {
      if (bucket.bar().isEmpty()) {
        continue;
      }
      BigDecimal close = bucket.bar().get().close();
      if (bucket.definition().key().contractId().equals(front)) {
        assertTrue(
            close.compareTo(new BigDecimal("5000")) >= 0
                && close.compareTo(new BigDecimal("6000")) < 0,
            () -> "front aggregate carries a non-front close: " + bucket.definition().key());
      } else {
        assertTrue(
            close.compareTo(new BigDecimal("9000")) >= 0
                && close.compareTo(new BigDecimal("10000")) < 0,
            () -> "second aggregate carries a non-second close: " + bucket.definition().key());
      }
    }
  }

  /** One synthetic minute bar for the mixing-ban exercise: flat OHLCV at {@code price}. */
  private static MinuteBar mixingBar(String contractId, Instant start, double price, long volume) {
    BigDecimal value = BigDecimal.valueOf(price);
    return new MinuteBar(
        contractId,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        value,
        value,
        value,
        value,
        volume,
        null,
        null,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        TpM1SyntheticFixtures.SOURCE);
  }

  /** Composes host, stub provider, real stager, and the given generation over the container. */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      TpM1AggregateGeneration generation)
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
                    "synthetic-parity-test",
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
                      writerSource(),
                      gate,
                      new DatabaseReadiness(writerSource(), WRITER),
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
                    case "MASSIVE_API_KEY" -> SECRET;
                    case "MARKET_DATA_DB_PASSWORD" -> DB_PASSWORD;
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
    try (Connection connection = adminConnection()) {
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

  private static TpM1SyntheticFixtures.Shape rooted(TpM1SyntheticFixtures.Shape base) {
    return TpM1SyntheticFixtures.withRootId(base, TpM1SyntheticFixtures.ROOT);
  }

  private static TpM1AggregateGeneration generationFor(DatasetId dataset) {
    return new TpM1AggregateGeneration(
        new TimescaleAggregatePreparation(
            writerSource(), new DatabaseReadiness(writerSource(), WRITER), datasetAccess(dataset)));
  }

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

  /** Independently recomputes the DST-aware America/New_York H4 anchor grid {2,6,10,14,18,22}. */
  private static NavigableSet<Instant> nyH4Boundaries(Instant hullStart, Instant closedThrough) {
    NavigableSet<Instant> boundaries = new TreeSet<>();
    int[] gridHours = {2, 6, 10, 14, 18, 22};
    LocalDate first = hullStart.atZone(NEW_YORK).toLocalDate().minusDays(1);
    LocalDate last = closedThrough.atZone(NEW_YORK).toLocalDate().plusDays(1);
    for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
      for (int hour : gridHours) {
        LocalDateTime local = LocalDateTime.of(date, LocalTime.of(hour, 0));
        for (ZoneOffset offset : NEW_YORK.getRules().getValidOffsets(local)) {
          boundaries.add(local.toInstant(offset));
        }
      }
    }
    return boundaries;
  }

  private static List<Definition> definitionsOf(BucketMapping mapping, MarketFrame frame) {
    return mapping.definitions().stream()
        .filter(definition -> definition.key().frame() == frame)
        .toList();
  }

  /** Maps every calendar minute of the enriched structure to its trading date. */
  private static Map<Instant, LocalDate> calendarMinuteIndex(
      List<CalendarDefinition> calendars, boolean tradingOnly) {
    Map<Instant, LocalDate> index = new HashMap<>();
    for (CalendarDefinition calendar : calendars) {
      for (Day day : calendar.days()) {
        List<PlannedRange> segments = new ArrayList<>(day.tradingSegments());
        if (!tradingOnly) {
          segments.addAll(day.closedSegments());
        }
        for (PlannedRange range : segments) {
          for (Instant minute = range.startInclusive();
              minute.isBefore(range.endExclusive());
              minute = minute.plusSeconds(60)) {
            index.put(minute, day.tradingDate());
          }
        }
      }
    }
    return index;
  }

  private static Day dayOf(List<Day> days, LocalDate tradingDate) {
    return days.stream()
        .filter(day -> day.tradingDate().equals(tradingDate))
        .findFirst()
        .orElseThrow(() -> new AssertionError("missing enriched day " + tradingDate));
  }

  private static ControlledAggregateSql.Row row(
      PreparedInputs prepared, MarketFrame frame, Instant bucketStart) {
    return prepared.sqlRows().stream()
        .filter(candidate ->
            candidate.frame.equals(frame.name()) && candidate.bucketStart.equals(bucketStart))
        .findFirst()
        .orElseThrow(() -> new AssertionError("missing " + frame + " row at " + bucketStart));
  }

  private static long countOf(PreparedInputs prepared, MarketFrame frame) {
    return prepared.sqlRows().stream().filter(row -> row.frame.equals(frame.name())).count();
  }

  private static void assertDecimal(String expectedPlain, BigDecimal actual) {
    assertNotNull(actual, () -> "expected decimal " + expectedPlain + " but was null");
    assertTrue(
        new BigDecimal(expectedPlain).compareTo(actual) == 0,
        () -> expectedPlain + " != " + actual.toPlainString());
  }

  private static Instant instant(String offsetDateTime) {
    return OffsetDateTime.parse(offsetDateTime).toInstant();
  }

  private static String attestationSql(DatasetId dataset, String column) {
    return "SELECT "
        + column
        + " FROM market_data.aggregate_attestation WHERE dataset_id = '"
        + dataset.value()
        + "'";
  }

  private static String scalar(String sql) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected exactly one row for " + sql);
      return rows.getString(1);
    }
  }

  private static Connection adminConnection() throws SQLException {
    return DriverManager.getConnection(
        DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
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
        Statement statement = connection.createStatement()) {
      for (String item : sql.split(";")) {
        if (!item.isBlank()) statement.execute(item);
      }
    }
  }
}
