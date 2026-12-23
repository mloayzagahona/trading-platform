package com.melg.trading.analysis.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ClosedTa4jSeriesTest {
  private static final String CONTRACT = "ESZ6";
  private static final String ROOT = "ES";
  private static final Instant T1430 = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant T1431 = Instant.parse("2026-12-18T14:31:00Z");
  private static final Instant T1432 = Instant.parse("2026-12-18T14:32:00Z");
  private static final Instant T1600 = Instant.parse("2026-12-18T16:00:00Z");

  private static SnapshotBar bar(
      String contract,
      MarketFrame frame,
      Instant start,
      Instant end,
      String price,
      Quality quality,
      boolean eligible,
      String reason) {
    Key key = new Key(contract, frame, start);
    BigDecimal value = new BigDecimal(price);
    BucketBar bucket =
        new BucketBar(key, end, value, value, value, value, 10L, new BigDecimal("1000.00"), 2L);
    StrictEligibility eligibility = new StrictEligibility(key, ROOT, eligible, reason, "decision");
    LocalDate date = start.atZone(java.time.ZoneOffset.UTC).toLocalDate();
    return new SnapshotBar(
        bucket,
        date,
        date.minusDays(date.getDayOfWeek().getValue() - 1),
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        quality,
        eligibility);
  }

  private static SnapshotBar eligible(String price, Instant start, Instant end) {
    return bar(
        CONTRACT, MarketFrame.M1, start, end, price, Quality.COMPLETE, true, "ACTIVE_CONTRACT");
  }

  @Test
  void usesActualTimesAndExactValues() {
    ClosedTa4jSeries dailySeries = new ClosedTa4jSeries(CONTRACT, MarketFrame.D1);
    SnapshotBar shortD1 =
        bar(
            CONTRACT,
            MarketFrame.D1,
            T1430,
            T1600,
            "20000.25",
            Quality.COMPLETE,
            true,
            "ACTIVE_CONTRACT");

    assertEquals(0, dailySeries.append(shortD1, T1600));
    assertEquals(0, new BigDecimal("20000.25").compareTo(dailySeries.averageClose(1, 0)));
    assertEquals(T1430, dailySeries.bar(0).getBeginTime());
    assertEquals(T1600, dailySeries.bar(0).getEndTime());
    assertEquals(Duration.ofMinutes(90), dailySeries.bar(0).getTimePeriod());
  }

  @Test
  void rejectsInvalidAppendWithoutAdvancing() {
    ClosedTa4jSeries series = new ClosedTa4jSeries(CONTRACT, MarketFrame.M1);
    SnapshotBar first = eligible("20000.00", T1430, T1431);
    SnapshotBar duplicate = eligible("20000.00", T1430, T1431);
    SnapshotBar wrongFrame =
        bar(
            CONTRACT,
            MarketFrame.M5,
            T1430,
            T1431,
            "20000.00",
            Quality.COMPLETE,
            true,
            "ACTIVE_CONTRACT");
    SnapshotBar wrongContract =
        bar(
            "NQZ6",
            MarketFrame.M1,
            T1430,
            T1431,
            "20000.00",
            Quality.COMPLETE,
            true,
            "ACTIVE_CONTRACT");
    SnapshotBar next = eligible("20000.50", T1431, T1432);
    SnapshotBar rounded = eligible("12345678901234567890123456789012345", T1431, T1432);
    SnapshotBar outOfOrder = eligible("20000.50", T1429(), T1430);
    SnapshotBar ineligible =
        bar(
            CONTRACT,
            MarketFrame.M1,
            T1431,
            T1432,
            "20000.50",
            Quality.COMPLETE,
            false,
            "INACTIVE_CONTRACT");

    assertEquals(0, series.append(first, T1431));
    assertThrows(SnapshotException.class, () -> series.append(wrongFrame, T1431));
    assertThrows(SnapshotException.class, () -> series.append(wrongContract, T1431));
    assertThrows(SnapshotException.class, () -> series.append(duplicate, T1431));
    assertThrows(SnapshotException.class, () -> series.append(next, T1431));
    assertThrows(SnapshotException.class, () -> series.append(rounded, T1432));
    assertThrows(SnapshotException.class, () -> series.append(outOfOrder, T1432));
    assertThrows(SnapshotException.class, () -> series.append(ineligible, T1432));
    assertEquals(1, series.append(next, T1432));
  }

  @Test
  void seedAcceptsInactiveCompleteButAppendRejectsIt() {
    ClosedTa4jSeries series = new ClosedTa4jSeries(CONTRACT, MarketFrame.M1);
    SnapshotBar inactive =
        bar(
            CONTRACT,
            MarketFrame.M1,
            T1430,
            T1431,
            "20000.00",
            Quality.COMPLETE,
            false,
            "INACTIVE_CONTRACT");
    assertThrows(SnapshotException.class, () -> series.append(inactive, T1431));
    assertEquals(0, series.seed(inactive, T1431));
    assertEquals(1, series.append(eligible("20000.25", T1431, T1432), T1432));
    assertEquals(0, new BigDecimal("20000.125").compareTo(series.averageClose(2, 1)));
  }

  private static Instant T1429() {
    return Instant.parse("2026-12-18T14:29:00Z");
  }
}
