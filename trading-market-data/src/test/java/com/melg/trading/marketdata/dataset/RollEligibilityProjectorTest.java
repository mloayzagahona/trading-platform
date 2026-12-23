package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RollEligibilityProjectorTest {
  private static final String ROOT = "ES";
  private static final String A = "ESM1";
  private static final String B = "ESZ1";
  private static final String C = "ESH2";
  private static final String DIGEST = "b".repeat(64);
  private static final Instant MONDAY = Instant.parse("2026-12-14T14:30:00Z");
  private static final Instant TUESDAY = Instant.parse("2026-12-15T14:30:00Z");
  private static final Instant WEDNESDAY = Instant.parse("2026-12-16T14:30:00Z");
  private static final Instant NEXT_MONDAY = Instant.parse("2026-12-21T14:30:00Z");

  private static ReducedBucket bucket(
      String contract,
      MarketFrame frame,
      LocalDate tradingDate,
      LocalDate weekMonday,
      Instant start,
      Instant end,
      Quality quality,
      String open,
      String high,
      String low,
      String close,
      long volume) {
    Key key = new Key(contract, frame, start);
    Definition definition =
        new Definition(
            key,
            ROOT,
            start,
            end,
            end,
            tradingDate,
            weekMonday,
            quality == Quality.PARTIAL_RANGE,
            quality == Quality.TRUNCATED);
    CoverageAssessment coverage =
        new CoverageAssessment(
            1,
            quality == Quality.UNKNOWN_GAP || quality == Quality.INVALID ? 0 : 1,
            0,
            0,
            quality == Quality.UNKNOWN_GAP ? 1 : 0,
            0L);
    Optional<BucketBar> bar =
        quality == Quality.UNKNOWN_GAP || quality == Quality.INVALID
            ? Optional.empty()
            : Optional.of(
                new BucketBar(
                    key,
                    end,
                    new BigDecimal(open),
                    new BigDecimal(high),
                    new BigDecimal(low),
                    new BigDecimal(close),
                    volume,
                    null,
                    null));
    return new ReducedBucket(definition, coverage, quality, bar);
  }

  private static ReducedBucket complete(
      String contract,
      MarketFrame frame,
      LocalDate tradingDate,
      LocalDate weekMonday,
      Instant start,
      Instant end,
      long volume) {
    return bucket(
        contract,
        frame,
        tradingDate,
        weekMonday,
        start,
        end,
        Quality.COMPLETE,
        "10",
        "12",
        "9",
        "11",
        volume);
  }

  private static RollDecision decision(
      String root,
      String prior,
      String selected,
      Instant effective,
      String reason,
      Long priorVolume,
      Long selectedVolume,
      String digest) {
    return new RollDecision(
        root,
        prior,
        selected,
        effective,
        effective,
        priorVolume,
        selectedVolume,
        reason,
        List.of("evidence"),
        digest);
  }

  @Test
  void w1SwitchOnlyChangesDerivedEligibility() {
    ReducedBucket w1Before =
        complete(
            A,
            MarketFrame.W1,
            LocalDate.parse("2026-12-14"),
            LocalDate.parse("2026-12-14"),
            MONDAY,
            NEXT_MONDAY,
            100);
    ReducedBucket w1After =
        new ReducedBucket(
            w1Before.definition(), w1Before.coverage(), w1Before.quality(), w1Before.bar());
    ReducedBucket d1Monday =
        complete(
            A,
            MarketFrame.D1,
            LocalDate.parse("2026-12-14"),
            LocalDate.parse("2026-12-14"),
            MONDAY,
            MONDAY.plusSeconds(3600),
            100);
    ReducedBucket d1Wednesday =
        complete(
            B,
            MarketFrame.D1,
            LocalDate.parse("2026-12-16"),
            LocalDate.parse("2026-12-14"),
            WEDNESDAY,
            WEDNESDAY.plusSeconds(3600),
            50);
    List<RollDecision> decisions =
        List.of(
            decision(ROOT, null, A, MONDAY, "WARMUP_SELECTED", 10L, 10L, DIGEST),
            decision(ROOT, A, B, WEDNESDAY, "VOLUME_SWITCH", 10L, 20L, DIGEST));

    List<StrictEligibility> projection =
        RollEligibilityProjector.project(List.of(w1Before, d1Monday, d1Wednesday), decisions);

    StrictEligibility w1 = entry(projection, w1Before);
    assertEquals(Quality.COMPLETE, w1After.quality(), "input W1 quality unchanged");
    assertEquals(w1Before.bar(), w1After.bar(), "input W1 OHLCV unchanged");
    assertFalse(w1.eligible());
    assertEquals("ROLL_PARTIAL_WEEK", w1.reason());
    assertEquals(ROOT, w1.root());
    assertTrue(w1.decisionReference() != null && !w1.decisionReference().isBlank());

    assertTrue(entry(projection, d1Monday).eligible());
    assertTrue(entry(projection, d1Wednesday).eligible());
  }

  @Test
  void boundarySwitchAtFirstSessionOfNewWeekDoesNotSplitWeek() {
    ReducedBucket weekOne =
        complete(
            A,
            MarketFrame.W1,
            LocalDate.parse("2026-12-14"),
            LocalDate.parse("2026-12-14"),
            MONDAY,
            LocalDate.parse("2026-12-18").atTime(21, 0).toInstant(ZoneOffset.UTC),
            100);
    ReducedBucket weekTwo =
        complete(
            B,
            MarketFrame.W1,
            LocalDate.parse("2026-12-21"),
            LocalDate.parse("2026-12-21"),
            NEXT_MONDAY,
            NEXT_MONDAY.plusSeconds(3600),
            50);
    List<RollDecision> decisions =
        List.of(
            decision(ROOT, null, A, MONDAY, "WARMUP_SELECTED", 10L, 10L, DIGEST),
            decision(ROOT, A, B, NEXT_MONDAY, "VOLUME_SWITCH", 10L, 20L, DIGEST));
    List<StrictEligibility> projection =
        RollEligibilityProjector.project(List.of(weekOne, weekTwo), decisions);
    assertTrue(entry(projection, weekOne).eligible());
    assertTrue(entry(projection, weekTwo).eligible());
  }

  @Test
  void unavailableInactiveAndCalendarIneligibleBucketsStayNonStrict() {
    ReducedBucket inactive =
        complete(
            C,
            MarketFrame.D1,
            LocalDate.parse("2026-12-14"),
            LocalDate.parse("2026-12-14"),
            MONDAY,
            MONDAY.plusSeconds(3600),
            10);
    ReducedBucket unavailable =
        complete(
            A,
            MarketFrame.D1,
            LocalDate.parse("2026-12-15"),
            LocalDate.parse("2026-12-14"),
            TUESDAY,
            TUESDAY.plusSeconds(3600),
            10);
    ReducedBucket partial =
        bucket(
            A,
            MarketFrame.M5,
            LocalDate.parse("2026-12-14"),
            LocalDate.parse("2026-12-14"),
            MONDAY,
            MONDAY.plusSeconds(300),
            Quality.PARTIAL_RANGE,
            "1",
            "2",
            "0",
            "1",
            1);
    ReducedBucket beforeDecision =
        complete(
            A,
            MarketFrame.M5,
            LocalDate.parse("2026-12-11"),
            LocalDate.parse("2026-12-07"),
            Instant.parse("2026-12-11T14:30:00Z"),
            Instant.parse("2026-12-11T14:35:00Z"),
            1);
    List<RollDecision> decisions =
        List.of(
            decision(ROOT, null, A, MONDAY, "WARMUP_SELECTED", 10L, 10L, DIGEST),
            decision(ROOT, A, null, TUESDAY, "MISSING_HISTORY", 10L, null, DIGEST));
    List<StrictEligibility> projection =
        RollEligibilityProjector.project(
            List.of(inactive, unavailable, partial, beforeDecision), decisions);

    StrictEligibility inactiveEntry = entry(projection, inactive);
    assertFalse(inactiveEntry.eligible());
    assertEquals("INACTIVE_CONTRACT", inactiveEntry.reason());

    StrictEligibility unavailableEntry = entry(projection, unavailable);
    assertFalse(unavailableEntry.eligible());
    assertEquals("ROLL_UNAVAILABLE", unavailableEntry.reason());
    assertTrue(unavailableEntry.decisionReference() != null);

    StrictEligibility partialEntry = entry(projection, partial);
    assertFalse(partialEntry.eligible());
    assertTrue(partialEntry.reason().startsWith("BUCKET_"));

    StrictEligibility beforeEntry = entry(projection, beforeDecision);
    assertFalse(beforeEntry.eligible());
    assertEquals("NO_ROLL_DECISION", beforeEntry.reason());
  }

  private static StrictEligibility entry(List<StrictEligibility> projection, ReducedBucket bucket) {
    return projection.stream()
        .filter(item -> item.bucket().equals(bucket.definition().key()))
        .findFirst()
        .orElseThrow();
  }
}
