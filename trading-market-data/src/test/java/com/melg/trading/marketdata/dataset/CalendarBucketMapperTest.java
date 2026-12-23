package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class CalendarBucketMapperTest {
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private static Instant instant(String value) {
    return Instant.parse(value);
  }

  private static PlannedRange range(String start, String end) {
    return new PlannedRange(instant(start), instant(end));
  }

  private static Day day(String date, PlannedRange... trading) {
    return new Day(LocalDate.parse(date), List.of(trading), List.of());
  }

  private static CalendarDefinition calendar(String root, List<Day> days) {
    return calendar(root, "2026.12", days);
  }

  private static CalendarDefinition calendar(String root, String version, List<Day> days) {
    String digest = CalendarDefinition.computeDigest(root, version, NEW_YORK, days);
    return new CalendarDefinition(root, version, digest, NEW_YORK, days);
  }

  private static MarketDataMetadata metadata(
      String contract, List<MarketDataMetadata.CoverageWindow> windows) {
    return metadata(contract, windows, List.of());
  }

  private static MarketDataMetadata metadata(
      String contract,
      List<MarketDataMetadata.CoverageWindow> windows,
      List<NoTradeEvidence> evidence) {
    Instant start =
        windows.stream()
            .map(CoverageWindow::start)
            .min(Instant::compareTo)
            .orElse(instant("2026-01-01T00:00:00Z"));
    Instant end =
        windows.stream()
            .map(CoverageWindow::end)
            .max(Instant::compareTo)
            .orElse(instant("2026-01-01T00:01:00Z"));
    return new MarketDataMetadata(
        "synthetic-source",
        List.of(new ContractTick(ROOT, "CME", "ES", contract, new BigDecimal("0.25"))),
        windows,
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        evidence,
        Map.of(),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MarketDataMetadata twoContracts(
      List<CoverageWindow> windows, List<ContractTick> ticks, List<NoTradeEvidence> evidence) {
    Instant start =
        windows.stream()
            .map(CoverageWindow::start)
            .min(Instant::compareTo)
            .orElse(instant("2026-01-01T00:00:00Z"));
    Instant end =
        windows.stream()
            .map(CoverageWindow::end)
            .max(Instant::compareTo)
            .orElse(instant("2026-01-01T00:01:00Z"));
    return new MarketDataMetadata(
        "synthetic-source",
        ticks,
        windows,
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        evidence,
        Map.of(),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static List<Instant> starts(BucketMapping mapping, String contractId, MarketFrame frame) {
    return mapping.definitions().stream()
        .filter(d -> d.key().contractId().equals(contractId) && d.key().frame() == frame)
        .map(d -> d.key().start())
        .toList();
  }

  private static Definition definition(
      BucketMapping mapping, String contractId, MarketFrame frame, String start) {
    Instant target = instant(start);
    return mapping.definitions().stream()
        .filter(d ->
            d.key().contractId().equals(contractId)
                && d.key().frame() == frame
                && d.key().start().equals(target))
        .findFirst()
        .orElseThrow();
  }

  private static MinuteBar bar(
      String contract,
      Instant start,
      String open,
      String high,
      String low,
      String close,
      long volume,
      String dollarVolume,
      Long tradeCount) {
    return new MinuteBar(
        contract,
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

  private static SnapshotException aggregateInvalid(Throwable error) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals("MD_AGGREGATE_INVALID", failure.category());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  @Test
  void mapsNewYorkTransitions() {
    List<Day> fallDays =
        List.of(day("2026-11-01", range("2026-11-01T04:00:00Z", "2026-11-01T09:00:00Z")));
    MarketDataMetadata fallMetadata =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-11-01T04:00:00Z"), instant("2026-11-01T09:00:00Z"))));
    BucketMapping fall =
        CalendarBucketMapper.map(
            fallMetadata,
            List.of(calendar(ROOT, fallDays)),
            Map.of(),
            instant("2026-11-01T09:00:00Z"));

    List<Instant> repeatedOneAmH1Starts =
        starts(fall, CONTRACT, MarketFrame.H1).stream()
            .filter(start -> start.atZone(NEW_YORK).toLocalTime().equals(LocalTime.of(1, 0)))
            .toList();
    assertEquals(
        List.of(instant("2026-11-01T05:00:00Z"), instant("2026-11-01T06:00:00Z")),
        repeatedOneAmH1Starts);

    List<Day> springDays =
        List.of(day("2026-03-08", range("2026-03-07T23:00:00Z", "2026-03-08T12:00:00Z")));
    MarketDataMetadata springMetadata =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-03-07T23:00:00Z"), instant("2026-03-08T12:00:00Z"))));
    BucketMapping spring =
        CalendarBucketMapper.map(
            springMetadata,
            List.of(calendar(ROOT, springDays)),
            Map.of(),
            instant("2026-03-08T12:00:00Z"));

    List<Instant> springH1Starts = starts(spring, CONTRACT, MarketFrame.H1);
    assertFalse(
        springH1Starts.stream()
            .anyMatch(start -> start.atZone(NEW_YORK).toLocalTime().equals(LocalTime.of(2, 0))),
        "nonexistent local 02:00 must not create an H1 bucket");
    assertEquals(
        List.of(
            instant("2026-03-07T23:00:00Z"),
            instant("2026-03-08T00:00:00Z"),
            instant("2026-03-08T01:00:00Z"),
            instant("2026-03-08T02:00:00Z"),
            instant("2026-03-08T03:00:00Z"),
            instant("2026-03-08T04:00:00Z"),
            instant("2026-03-08T05:00:00Z"),
            instant("2026-03-08T06:00:00Z"),
            instant("2026-03-08T07:00:00Z"),
            instant("2026-03-08T08:00:00Z"),
            instant("2026-03-08T09:00:00Z"),
            instant("2026-03-08T10:00:00Z"),
            instant("2026-03-08T11:00:00Z")),
        springH1Starts);
    assertFalse(
        starts(spring, CONTRACT, MarketFrame.H4).contains(instant("2026-03-08T07:00:00Z")),
        "nonexistent local 02:00 must not add an H4 boundary");
  }

  @Test
  void keepsDatedRootsSeparate() {
    List<Day> nqDays =
        List.of(
            day("2026-12-14", range("2026-12-14T14:30:00Z", "2026-12-14T14:35:00Z")),
            day("2026-12-15", range("2026-12-15T14:30:00Z", "2026-12-15T14:35:00Z")));
    List<Day> esDays =
        List.of(day("2026-12-14", range("2026-12-14T14:30:00Z", "2026-12-14T14:35:00Z")));
    List<CoverageWindow> windows =
        List.of(
            new CoverageWindow(
                "NQM1", instant("2026-12-14T14:30:00Z"), instant("2026-12-14T14:35:00Z")),
            new CoverageWindow(
                "NQM1", instant("2026-12-15T14:30:00Z"), instant("2026-12-15T14:35:00Z")),
            new CoverageWindow(
                "ESM1", instant("2026-12-14T14:30:00Z"), instant("2026-12-14T14:35:00Z")),
            new CoverageWindow(
                "ESM1", instant("2026-12-15T14:30:00Z"), instant("2026-12-15T14:35:00Z")));
    List<ContractTick> ticks =
        List.of(
            new ContractTick("NQ", "CME", "NQ", "NQM1", new BigDecimal("0.25")),
            new ContractTick("ES", "CME", "ES", "ESM1", new BigDecimal("0.25")));
    MarketDataMetadata meta = twoContracts(windows, ticks, List.of());

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                CalendarBucketMapper.map(
                    meta,
                    List.of(calendar("NQ", nqDays), calendar("ES", esDays)),
                    Map.of(),
                    instant("2026-12-15T14:35:00Z")));
    aggregateInvalid(failure);
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> invalidCalendarCases() {
    Day validDay = day("2026-12-14", range("2026-12-14T14:30:00Z", "2026-12-14T14:35:00Z"));
    CalendarDefinition overlap =
        calendar(
            ROOT,
            List.of(
                day(
                    "2026-12-14",
                    range("2026-12-14T14:30:00Z", "2026-12-14T14:35:00Z"),
                    range("2026-12-14T14:34:00Z", "2026-12-14T14:40:00Z"))));
    CalendarDefinition duplicates = calendar(ROOT, List.of(validDay, validDay));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, List.of(validDay));
    CalendarDefinition mismatch =
        new CalendarDefinition(ROOT, "2026.12", SENTINEL, NEW_YORK, List.of(validDay));
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of("overlapping segments", overlap),
        org.junit.jupiter.params.provider.Arguments.of("duplicate dates", duplicates),
        org.junit.jupiter.params.provider.Arguments.of("hash mismatch", mismatch));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCalendarCases")
  void rejectsInvalidCalendarDefinitions(String name, CalendarDefinition calendar) {
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-14T14:30:00Z"), instant("2026-12-14T14:35:00Z"))));
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                CalendarBucketMapper.map(
                    meta, List.of(calendar), Map.of(), instant("2026-12-14T14:35:00Z")));
    aggregateInvalid(failure);
    assertNotNull(failure.category());
  }

  @Test
  void labelsSundayEveningAsMondayAndAnchorsH4() {
    Day monday = day("2026-12-14", range("2026-12-13T23:00:00Z", "2026-12-14T03:00:00Z"));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-13T23:00:00Z"), instant("2026-12-14T03:00:00Z"))));
    BucketMapping mapping =
        CalendarBucketMapper.map(
            meta,
            List.of(calendar(ROOT, List.of(monday))),
            Map.of(),
            instant("2026-12-14T03:00:00Z"));

    Definition d1 = definition(mapping, CONTRACT, MarketFrame.D1, "2026-12-13T23:00:00Z");
    assertEquals(LocalDate.parse("2026-12-14"), d1.tradingDate());
    assertEquals(LocalDate.parse("2026-12-14"), d1.weekMonday());

    Definition w1 = definition(mapping, CONTRACT, MarketFrame.W1, "2026-12-13T23:00:00Z");
    assertEquals(LocalDate.parse("2026-12-14"), w1.tradingDate());
    assertEquals(LocalDate.parse("2026-12-14"), w1.weekMonday());

    Definition h4 = definition(mapping, CONTRACT, MarketFrame.H4, "2026-12-13T23:00:00Z");
    assertEquals(LocalDate.parse("2026-12-14"), h4.tradingDate());
    assertEquals(LocalDate.parse("2026-12-14"), h4.weekMonday());

    assertFalse(
        mapping.definitions().stream()
            .anyMatch(d ->
                d.key().frame() == MarketFrame.M1
                    && d.key().start().equals(instant("2026-12-13T23:00:00Z"))
                    && !d.tradingDate().equals(LocalDate.parse("2026-12-14"))));
  }

  @Test
  void marksClippedAndPartialBucketsAndWithholdsFormingBuckets() {
    // Clipped at the end of a trading segment: M5 grid cell 14:30-14:35 clipped at 14:33.
    Day clippedDay = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:33:00Z"));
    MarketDataMetadata clippedMeta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:33:00Z"))));
    BucketMapping clipped =
        CalendarBucketMapper.map(
            clippedMeta,
            List.of(calendar(ROOT, List.of(clippedDay))),
            Map.of(),
            instant("2026-12-18T14:33:00Z"));

    Definition clippedM5 = definition(clipped, CONTRACT, MarketFrame.M5, "2026-12-18T14:30:00Z");
    assertEquals(instant("2026-12-18T14:33:00Z"), clippedM5.actualEnd());
    assertTrue(clippedM5.truncated());
    assertFalse(clippedM5.partialRange());

    List<MinuteBar> clippedBars =
        List.of(
            bar(CONTRACT, instant("2026-12-18T14:30:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:31:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:32:00Z"), "1", "2", "0", "1", 1, null, null));
    ReducedBucket reducedClipped =
        ReferenceCandleReducer.reduce(clipped, clippedBars.stream()).stream()
            .filter(r -> r.definition().key().equals(clippedM5.key()))
            .findFirst()
            .orElseThrow();
    assertEquals(Quality.TRUNCATED, reducedClipped.quality());
    assertEquals(
        instant("2026-12-18T14:33:00Z"), reducedClipped.bar().orElseThrow().availability());
    assertNotNull(reducedClipped.bar().orElseThrow().actualEnd());

    // Range end clips a closed bucket whose natural calendar end is within closedThrough.
    Day fullDay = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:40:00Z"));
    MarketDataMetadata rangeMeta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:37:00Z"))));
    BucketMapping rangeCut =
        CalendarBucketMapper.map(
            rangeMeta,
            List.of(calendar(ROOT, List.of(fullDay))),
            Map.of(),
            instant("2026-12-18T14:40:00Z"));
    Definition rangePartial =
        definition(rangeCut, CONTRACT, MarketFrame.M5, "2026-12-18T14:35:00Z");
    assertEquals(instant("2026-12-18T14:37:00Z"), rangePartial.actualEnd());
    assertTrue(rangePartial.partialRange());
    List<MinuteBar> partialBars =
        List.of(
            bar(CONTRACT, instant("2026-12-18T14:35:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:36:00Z"), "1", "2", "0", "1", 1, null, null));
    ReducedBucket reducedPartial =
        ReferenceCandleReducer.reduce(rangeCut, partialBars.stream()).stream()
            .filter(r -> r.definition().key().equals(rangePartial.key()))
            .findFirst()
            .orElseThrow();
    assertEquals(Quality.PARTIAL_RANGE, reducedPartial.quality());

    // Listing end also clips a closed bucket.
    MarketDataMetadata listingMeta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:40:00Z"))));
    BucketMapping listingCut =
        CalendarBucketMapper.map(
            listingMeta,
            List.of(calendar(ROOT, List.of(fullDay))),
            Map.of(CONTRACT, range("2026-12-18T14:30:00Z", "2026-12-18T14:37:00Z")),
            instant("2026-12-18T14:40:00Z"));
    Definition listingPartial =
        definition(listingCut, CONTRACT, MarketFrame.M5, "2026-12-18T14:35:00Z");
    assertEquals(instant("2026-12-18T14:37:00Z"), listingPartial.actualEnd());
    assertTrue(listingPartial.partialRange());
    assertEquals(
        Quality.PARTIAL_RANGE,
        ReferenceCandleReducer.reduce(listingCut, partialBars.stream()).stream()
            .filter(r -> r.definition().key().equals(listingPartial.key()))
            .findFirst()
            .orElseThrow()
            .quality());

    // A bucket whose natural calendar end is after closedThrough is forming and withheld.
    BucketMapping forming =
        CalendarBucketMapper.map(
            listingMeta,
            List.of(calendar(ROOT, List.of(fullDay))),
            Map.of(),
            instant("2026-12-18T14:37:00Z"));
    assertFalse(
        starts(forming, CONTRACT, MarketFrame.M5).contains(instant("2026-12-18T14:35:00Z")));
    assertTrue(starts(forming, CONTRACT, MarketFrame.M5).contains(instant("2026-12-18T14:30:00Z")));
  }

  @Test
  void withholdsDailyAndWeeklyBucketsUntilTheirNaturalEndReachesClosedThrough() {
    Day fullDay = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:40:00Z"));
    CalendarDefinition calendar = calendar(ROOT, List.of(fullDay));
    MarketDataMetadata fullMeta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:40:00Z"))));
    BucketMapping forming =
        CalendarBucketMapper.map(
            fullMeta, List.of(calendar), Map.of(), instant("2026-12-18T14:37:00Z"));
    assertTrue(starts(forming, CONTRACT, MarketFrame.D1).isEmpty());
    assertTrue(starts(forming, CONTRACT, MarketFrame.W1).isEmpty());

    MarketDataMetadata rangeMeta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:37:00Z"))));
    BucketMapping rangeCut =
        CalendarBucketMapper.map(
            rangeMeta, List.of(calendar), Map.of(), instant("2026-12-18T14:37:00Z"));
    assertTrue(starts(rangeCut, CONTRACT, MarketFrame.D1).isEmpty());
    assertTrue(starts(rangeCut, CONTRACT, MarketFrame.W1).isEmpty());

    BucketMapping closed =
        CalendarBucketMapper.map(
            fullMeta, List.of(calendar), Map.of(), instant("2026-12-18T14:40:00Z"));
    Definition d1 = definition(closed, CONTRACT, MarketFrame.D1, "2026-12-18T14:30:00Z");
    assertEquals(instant("2026-12-18T14:40:00Z"), d1.actualEnd());
    assertTrue(starts(closed, CONTRACT, MarketFrame.W1).contains(instant("2026-12-18T14:30:00Z")));
  }

  @Test
  void mapsClosedSegmentsAsClosureAndReducesScheduledClosureMinutes() {
    PlannedRange first = range("2026-12-18T14:30:00Z", "2026-12-18T14:31:00Z");
    PlannedRange closed = range("2026-12-18T14:31:00Z", "2026-12-18T14:33:00Z");
    PlannedRange second = range("2026-12-18T14:33:00Z", "2026-12-18T14:34:00Z");
    Day day = new Day(LocalDate.parse("2026-12-18"), List.of(first, second), List.of(closed));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:34:00Z"))));
    BucketMapping mapping =
        CalendarBucketMapper.map(
            meta, List.of(calendar(ROOT, List.of(day))), Map.of(), instant("2026-12-18T14:34:00Z"));

    assertTrue(
        mapping.memberships().stream()
            .anyMatch(membership ->
                membership.bucket().frame() == MarketFrame.M1
                    && membership.minuteStart().equals(instant("2026-12-18T14:31:00Z"))
                    && membership.kind()
                        == com.melg.trading.core.marketdata.BucketMapping.MinuteKind.CLOSURE));
    Definition d1 = definition(mapping, CONTRACT, MarketFrame.D1, "2026-12-18T14:30:00Z");
    assertEquals(instant("2026-12-18T14:34:00Z"), d1.actualEnd());
    List<MinuteBar> bars =
        List.of(
            bar(CONTRACT, instant("2026-12-18T14:30:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:33:00Z"), "1", "2", "0", "1", 1, null, null));
    ReducedBucket reduced =
        ReferenceCandleReducer.reduce(mapping, bars.stream()).stream()
            .filter(bucket -> bucket.definition().key().equals(d1.key()))
            .findFirst()
            .orElseThrow();
    assertEquals(4, reduced.coverage().expectedTradingMinutes());
    assertEquals(2, reduced.coverage().observedMinutes());
    assertEquals(2, reduced.coverage().scheduledClosureMinutes());
    assertEquals(Quality.COMPLETE, reduced.quality());
  }

  @Test
  void rejectsContradictoryDatedEvidence() {
    Day tradingDay = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:31:00Z"));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:31:00Z"))),
            List.of(
                new NoTradeEvidence(
                    CONTRACT,
                    instant("2026-12-18T14:30:00Z"),
                    NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                    "contradicts trading segment")));
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                CalendarBucketMapper.map(
                    meta,
                    List.of(calendar(ROOT, List.of(tradingDay))),
                    Map.of(),
                    instant("2026-12-18T14:31:00Z")));
    aggregateInvalid(failure);
  }

  @Test
  void documentedHaltOnTradingMinuteBecomesVerifiedNoTradeMembership() {
    Day day = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:34:00Z"));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:34:00Z"))),
            List.of(
                new NoTradeEvidence(
                    CONTRACT,
                    instant("2026-12-18T14:31:00Z"),
                    NoTradeEvidence.Kind.DOCUMENTED_HALT,
                    "exchange halt notice")));
    BucketMapping mapping =
        CalendarBucketMapper.map(
            meta, List.of(calendar(ROOT, List.of(day))), Map.of(), instant("2026-12-18T14:34:00Z"));

    assertTrue(
        mapping.memberships().stream()
            .anyMatch(membership ->
                membership.bucket().frame() == MarketFrame.M1
                    && membership.minuteStart().equals(instant("2026-12-18T14:31:00Z"))
                    && membership.kind()
                        == com.melg.trading.core.marketdata.BucketMapping.MinuteKind
                            .VERIFIED_NO_TRADE));
    // corroborated missing minutes never create bars: reducing over the other observed
    // minutes keeps five-counter bucket semantics with the halt counted as verified no
    // trade and no unknown residue
    Definition d1 = definition(mapping, CONTRACT, MarketFrame.D1, "2026-12-18T14:30:00Z");
    List<MinuteBar> bars =
        List.of(
            bar(CONTRACT, instant("2026-12-18T14:30:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:32:00Z"), "1", "2", "0", "1", 1, null, null),
            bar(CONTRACT, instant("2026-12-18T14:33:00Z"), "1", "2", "0", "1", 1, null, null));
    ReducedBucket reduced =
        ReferenceCandleReducer.reduce(mapping, bars.stream()).stream()
            .filter(bucket -> bucket.definition().key().equals(d1.key()))
            .findFirst()
            .orElseThrow();
    assertEquals(4, reduced.coverage().expectedTradingMinutes());
    assertEquals(3, reduced.coverage().observedMinutes());
    assertEquals(1, reduced.coverage().verifiedNoTradeMinutes());
    assertEquals(0, reduced.coverage().scheduledClosureMinutes());
    assertEquals(0, reduced.coverage().unknownMinutes());
    assertEquals(0, reduced.coverage().documentedHaltMinutes());
    assertEquals(Quality.COMPLETE, reduced.quality());
  }

  @Test
  void documentedHaltOnClosedMinuteIsContradictoryEvidence() {
    Day day =
        new Day(
            LocalDate.parse("2026-12-18"),
            List.of(range("2026-12-18T14:30:00Z", "2026-12-18T14:31:00Z")),
            List.of(range("2026-12-18T14:31:00Z", "2026-12-18T14:32:00Z")));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:32:00Z"))),
            List.of(
                new NoTradeEvidence(
                    CONTRACT,
                    instant("2026-12-18T14:31:00Z"),
                    NoTradeEvidence.Kind.DOCUMENTED_HALT,
                    "contradicts closed segment")));
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                CalendarBucketMapper.map(
                    meta,
                    List.of(calendar(ROOT, List.of(day))),
                    Map.of(),
                    instant("2026-12-18T14:32:00Z")));
    aggregateInvalid(failure);
    assertEquals("MD_AGGREGATE_INVALID: contradictory calendar evidence", failure.getMessage());
  }

  @Test
  void mapsAllSevenAggregateFramesWithoutCrossContractMixing() {
    Day esDay = day("2026-12-18", range("2026-12-18T14:30:00Z", "2026-12-18T14:35:00Z"));
    MarketDataMetadata meta =
        metadata(
            CONTRACT,
            List.of(
                new CoverageWindow(
                    CONTRACT, instant("2026-12-18T14:30:00Z"), instant("2026-12-18T14:35:00Z"))));
    BucketMapping mapping =
        CalendarBucketMapper.map(
            meta,
            List.of(calendar(ROOT, List.of(esDay))),
            Map.of(),
            instant("2026-12-18T14:35:00Z"));

    for (MarketFrame frame :
        List.of(
            MarketFrame.M5,
            MarketFrame.M15,
            MarketFrame.M30,
            MarketFrame.H1,
            MarketFrame.H4,
            MarketFrame.D1,
            MarketFrame.W1)) {
      assertTrue(
          mapping.definitions().stream()
              .anyMatch(d -> d.key().frame() == frame && d.key().contractId().equals(CONTRACT)),
          () -> "missing frame " + frame);
    }
    assertTrue(mapping.definitions().stream().anyMatch(d -> d.key().frame() == MarketFrame.M1));
    List<ReducedBucket> reduced =
        ReferenceCandleReducer.reduce(
            mapping,
            Stream.of(
                bar(CONTRACT, instant("2026-12-18T14:30:00Z"), "1", "2", "0", "1", 1, null, null)));
    assertTrue(
        reduced.stream().allMatch(r -> r.definition().key().frame() != MarketFrame.M1),
        "M1 is mapped for projection, not reduced or parity-attested");
    assertTrue(reduced.stream().allMatch(r -> r.definition().key().contractId().equals(CONTRACT)));
  }
}
