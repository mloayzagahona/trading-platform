package com.melg.trading.analysis.fixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.Readiness;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ThreeCloseAverageProviderTest {
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void warmsUpAndIgnoresAggregatesAndTruncatedBars() {
    var consumer =
        new AnalysisConsumer(
            new AnalysisProviderRegistry(List.of(new ThreeCloseAverageProvider())).resolve(),
            (snapshot, results) -> {});
    assertEquals(
        Readiness.NOT_READY, consumer.onSnapshot(snapshot(1, "1", false)).getFirst().readiness());
    assertEquals(
        Readiness.NOT_READY, consumer.onSnapshot(snapshot(2, "100", true)).getFirst().readiness());
    assertEquals(
        Readiness.NOT_READY, consumer.onSnapshot(snapshot(3, "2", false)).getFirst().readiness());
    var result = consumer.onSnapshot(snapshot(4, "3", false)).getFirst();
    assertEquals(Readiness.READY, result.readiness());
    assertEquals(new BigDecimal("2.00000000"), result.value());
  }

  @Test
  void independentRunsRepeatFixtureResults() {
    var plan = new AnalysisProviderRegistry(List.of(new ThreeCloseAverageProvider())).resolve();
    var one = new AnalysisConsumer(plan, (snapshot, results) -> {});
    var two = new AnalysisConsumer(plan, (snapshot, results) -> {});
    for (int i = 1; i <= 4; i++) {
      assertEquals(
          one.onSnapshot(snapshot(i, Integer.toString(i), false)),
          two.onSnapshot(snapshot(i, Integer.toString(i), false)));
    }
    assertFalse(
        new AnalysisConsumer(plan, (snapshot, results) -> {})
                .onSnapshot(snapshot(1, "1", false))
                .getFirst()
                .readiness()
            == Readiness.READY);
  }

  private static MarketSnapshot snapshot(int minute, String close, boolean truncated) {
    Instant end = START.plusSeconds(minute * 60L);
    BigDecimal value = new BigDecimal(close);
    var base =
        new CandleBar(
            "test",
            Timeframe.MINUTE_1,
            end.minusSeconds(60),
            end,
            end,
            minute,
            value,
            value,
            value,
            value,
            1,
            truncated);
    var aggregate =
        new CandleBar(
            "test",
            Timeframe.MINUTE_5,
            end.minusSeconds(300),
            end,
            end,
            minute,
            BigDecimal.TEN,
            BigDecimal.TEN,
            BigDecimal.TEN,
            BigDecimal.TEN,
            5,
            false);
    return new MarketSnapshot(end, List.of(new BarClosed(base), new BarClosed(aggregate)));
  }
}
