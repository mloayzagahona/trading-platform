package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.BucketMapping.MinuteKind;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ReferenceCandleReducerTest {
  private static final String CONTRACT = "ESM1";
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private static Definition definition(
      MarketFrame frame, boolean partialRange, boolean truncated, Instant start, Instant end) {
    return new Definition(
        new Key(CONTRACT, frame, start),
        "ES",
        start,
        end,
        end,
        LocalDate.parse("2026-12-18"),
        LocalDate.parse("2026-12-14"),
        partialRange,
        truncated);
  }

  private static BucketMapping mapping(Definition definition, List<Membership> memberships) {
    return new BucketMapping(List.of(definition), List.copyOf(memberships));
  }

  private static Membership membership(
      Definition definition, Instant minuteStart, MinuteKind kind) {
    return new Membership(definition.key(), minuteStart, kind);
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
    return bar(
        start,
        open,
        high,
        low,
        close,
        volume,
        dollarVolume,
        tradeCount,
        Quality.COMPLETE,
        "synthetic");
  }

  private static MinuteBar bar(
      Instant start,
      String open,
      String high,
      String low,
      String close,
      long volume,
      String dollarVolume,
      Long tradeCount,
      Quality quality,
      String source) {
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
        quality,
        source);
  }

  private static SnapshotException aggregateInvalid(Throwable error) {
    SnapshotException failure = assertInstanceOf(SnapshotException.class, error);
    assertEquals("MD_AGGREGATE_INVALID", failure.category());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  @Test
  void reducesExactValuesWithoutInventingPrices() {
    Instant start = START;
    Instant end = start.plusSeconds(120);
    Definition m5 = definition(MarketFrame.M5, false, false, start, end);
    BucketMapping map =
        mapping(
            m5,
            List.of(
                membership(m5, start, MinuteKind.SCHEDULED_TRADING),
                membership(m5, start.plusSeconds(60), MinuteKind.SCHEDULED_TRADING)));
    MinuteBar first = bar(start, "10.0000000000000001", "12", "9", "11", 2, null, null);
    MinuteBar second = bar(start.plusSeconds(60), "11", "13", "10", "12", 3, "0.1", 2L);
    MinuteBar secondWithDollar =
        new MinuteBar(
            second.contractId(),
            second.timeframe(),
            second.barStart(),
            second.barEnd(),
            second.open(),
            second.high(),
            second.low(),
            second.close(),
            second.volume(),
            new BigDecimal("0.2"),
            3L,
            1,
            1,
            1,
            0,
            Quality.COMPLETE,
            "synthetic");

    ReducedBucket reduced =
        ReferenceCandleReducer.reduce(map, Stream.of(secondWithDollar, first)).getFirst();
    BucketBar bar = reduced.bar().orElseThrow();
    assertEquals(new BigDecimal("10.0000000000000001"), bar.open());
    assertEquals(new BigDecimal("13"), bar.high());
    assertEquals(new BigDecimal("9"), bar.low());
    assertEquals(new BigDecimal("12"), bar.close());
    assertEquals(5L, bar.volume());
    assertNull(bar.dollarVolume(), "any absent optional input keeps the sum null");
    assertNull(bar.tradeCount(), "any absent optional trade count keeps the sum null");
    assertEquals(Quality.COMPLETE, reduced.quality());
    assertEquals(new CoverageAssessment(2, 2, 0, 0, 0, 0L), reduced.coverage());

    // Both optional inputs present sum exactly, including 0.1 + 0.2 = 0.3 and 2 + 3 = 5.
    MinuteBar firstPresent = bar(start, "10", "12", "9", "11", 2, "0.1", 2L);
    MinuteBar secondPresent = bar(start.plusSeconds(60), "11", "13", "10", "12", 3, "0.2", 3L);
    ReducedBucket summed =
        ReferenceCandleReducer.reduce(map, Stream.of(secondPresent, firstPresent)).getFirst();
    BucketBar summedBar = summed.bar().orElseThrow();
    assertEquals(0, new BigDecimal("0.3").compareTo(summedBar.dollarVolume()));
    assertEquals(Long.valueOf(5L), summedBar.tradeCount());
    assertEquals(5L, summedBar.volume());
  }

  @Test
  void rejectsOverflowingIntegerSumsSafely() {
    Definition m5 = definition(MarketFrame.M5, false, false, START, START.plusSeconds(60));
    BucketMapping map = mapping(m5, List.of(membership(m5, START, MinuteKind.SCHEDULED_TRADING)));

    SnapshotException volumeOverflow =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    map,
                    Stream.of(
                        new MinuteBar(
                            CONTRACT,
                            Timeframe.MINUTE_1,
                            START,
                            START.plusSeconds(60),
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            Long.MAX_VALUE,
                            null,
                            null,
                            1,
                            1,
                            1,
                            0,
                            Quality.COMPLETE,
                            "synthetic"),
                        new MinuteBar(
                            CONTRACT,
                            Timeframe.MINUTE_1,
                            START,
                            START.plusSeconds(60),
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            1,
                            null,
                            null,
                            1,
                            1,
                            1,
                            0,
                            Quality.COMPLETE,
                            "synthetic"))));
    aggregateInvalid(volumeOverflow);

    Instant second = START.plusSeconds(60);
    Definition twoMinute = definition(MarketFrame.M5, false, false, START, second.plusSeconds(60));
    BucketMapping twoMap =
        mapping(
            twoMinute,
            List.of(
                membership(twoMinute, START, MinuteKind.SCHEDULED_TRADING),
                membership(twoMinute, second, MinuteKind.SCHEDULED_TRADING)));
    SnapshotException tradeCountOverflow =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    twoMap,
                    Stream.of(
                        bar(START, "1", "1", "1", "1", 1, null, Long.MAX_VALUE),
                        bar(second, "1", "1", "1", "1", 1, null, 1L))));
    aggregateInvalid(tradeCountOverflow);
  }

  @Test
  void fullyEvidencedClosureAndNoTradeProduceNoBar() {
    Instant start = START;
    Definition bucket = definition(MarketFrame.M5, false, false, start, start.plusSeconds(180));
    BucketMapping map =
        mapping(
            bucket,
            List.of(
                membership(bucket, start, MinuteKind.CLOSURE),
                membership(bucket, start.plusSeconds(60), MinuteKind.VERIFIED_NO_TRADE),
                membership(bucket, start.plusSeconds(120), MinuteKind.CLOSURE)));
    ReducedBucket reduced = ReferenceCandleReducer.reduce(map, Stream.empty()).getFirst();
    assertTrue(
        reduced.bar().isEmpty(), "fully evidenced closure/no-trade must not fabricate a bar");
    assertEquals(0, reduced.coverage().observedMinutes());
    assertEquals(new CoverageAssessment(3, 0, 1, 2, 0, 0L), reduced.coverage());
    assertEquals(Quality.COMPLETE, reduced.quality());
  }

  static Stream<Arguments> qualityPrecedenceCases() {
    return Stream.of(
        Arguments.of(false, false, false, Quality.COMPLETE),
        Arguments.of(false, true, false, Quality.TRUNCATED),
        Arguments.of(true, true, false, Quality.PARTIAL_RANGE),
        Arguments.of(true, true, true, Quality.UNKNOWN_GAP),
        Arguments.of(true, true, true, Quality.INVALID));
  }

  @ParameterizedTest
  @MethodSource("qualityPrecedenceCases")
  void appliesQualityPrecedence(
      boolean partialRange, boolean truncated, boolean gap, Quality expected) {
    boolean invalid = expected == Quality.INVALID;
    Instant start = START;
    Instant end = start.plusSeconds(gap || invalid ? 120 : 60);
    Definition bucket = definition(MarketFrame.M5, partialRange, truncated, start, end);
    List<Membership> memberships = new ArrayList<>();
    memberships.add(membership(bucket, start, MinuteKind.SCHEDULED_TRADING));
    if (gap || invalid) {
      memberships.add(membership(bucket, start.plusSeconds(60), MinuteKind.SCHEDULED_TRADING));
    }
    BucketMapping map = mapping(bucket, memberships);
    List<MinuteBar> bars = new ArrayList<>();
    bars.add(
        bar(
            start,
            "1",
            "1",
            "1",
            "1",
            1,
            null,
            null,
            invalid ? Quality.INVALID : Quality.COMPLETE,
            "synthetic"));
    ReducedBucket reduced = ReferenceCandleReducer.reduce(map, bars.stream()).getFirst();
    assertEquals(expected, reduced.quality());
  }

  @Test
  void rejectsOutsideMembershipDuplicateAndContradictoryObservations() {
    Definition bucket = definition(MarketFrame.M5, false, false, START, START.plusSeconds(120));
    BucketMapping map =
        mapping(
            bucket,
            List.of(
                membership(bucket, START, MinuteKind.SCHEDULED_TRADING),
                membership(bucket, START.plusSeconds(60), MinuteKind.VERIFIED_NO_TRADE)));

    SnapshotException outside =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    map,
                    Stream.of(
                        bar(
                            START.plusSeconds(120),
                            "1",
                            "1",
                            "1",
                            "1",
                            1,
                            null,
                            null,
                            Quality.COMPLETE,
                            SENTINEL))));
    aggregateInvalid(outside);

    SnapshotException duplicate =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    map,
                    Stream.of(
                        bar(START, "1", "1", "1", "1", 1, null, null),
                        bar(START, "1", "1", "1", "1", 1, null, null))));
    aggregateInvalid(duplicate);

    SnapshotException contradictory =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    map,
                    Stream.of(
                        bar(
                            START.plusSeconds(60),
                            "1",
                            "1",
                            "1",
                            "1",
                            1,
                            null,
                            null,
                            Quality.COMPLETE,
                            SENTINEL))));
    aggregateInvalid(contradictory);
  }
}
