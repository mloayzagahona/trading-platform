package com.melg.trading.analysis.jadecap;

import static com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.LOCATION_EQ;
import static com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.OUTSIDE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class JadeCapAnalysisProviderTest {
  private static final Instant ORIGIN = Instant.parse("2026-03-09T00:00:00Z");
  private static final ExchangeCalendar CONTINUOUS = calendar(minute -> true);

  @Test
  void bindsBothCapabilitiesUsingUnchangedAnalysisApi() {
    var provider = new JadeCapAnalysisProvider(12, CONTINUOUS);
    assertEquals(AnalysisApi.CURRENT, provider.descriptor().apiVersion());
    assertEquals(Set.of(OUTSIDE, LOCATION_EQ), provider.descriptor().providedCapabilities());
    var registry = new AnalysisProviderRegistry(List.of(provider));
    assertEquals(
        Set.of(OUTSIDE, LOCATION_EQ), registry.bind(Set.of(OUTSIDE, LOCATION_EQ)).keySet());
  }

  @Test
  void detectsMirroredOutsideBarsButRejectsEqualityAndInvalidPairs() {
    var prior = bar(0, 98, 102, 100);
    assertEquals(
        Direction.LONG, JadeCapPatterns.outside(prior, bar(1, 97, 104, 103)).orElseThrow());
    assertEquals(
        Direction.SHORT, JadeCapPatterns.outside(prior, bar(1, 96, 103, 97)).orElseThrow());
    for (var invalid :
        List.of(
            bar(1, 98, 104, 103),
            bar(1, 97, 104, 102),
            bar(1, 96, 102, 97),
            bar(1, 96, 103, 98),
            bar(1, 97, 102, 103),
            bar(1, 100, 100, 100),
            bar(2, 97, 104, 103),
            bar(1, 97, 104, 103, true))) {
      assertTrue(JadeCapPatterns.outside(prior, invalid).isEmpty(), invalid.toString());
    }
  }

  @Test
  void evaluatesOnlyTheExactLookbackAndPermitsLocationEquality() {
    var setup = bar(13, 96, 105, 103);
    var consumer = consumer(12, CONTINUOUS);
    observe(consumer, bar(0, 95, 102, 100));
    observe(consumer, bar(1, 96, 102, 100));
    IntStream.rangeClosed(2, 12).forEach(i -> observe(consumer, bar(i, 98, 102, 100)));
    var location = observe(consumer, setup).evidence().getLast();
    assertEquals(LOCATION_EQ, location.capabilityId());
    assertEquals(13, location.sourceBars().size());
    assertEquals(bar(1, 96, 102, 100), location.sourceBars().getFirst());
    assertEquals(bar(12, 98, 102, 100), location.sourceBars().get(11));
    assertEquals(setup, location.sourceBars().getLast());
    assertEquals("12", location.attributes().get("lookback"));
    assertTrue(
        JadeCapPatterns.atExtreme(
            Direction.SHORT, bar(2, 95, 104, 97), List.of(bar(0, 98, 104, 100))));
    assertFalse(JadeCapPatterns.atExtreme(Direction.LONG, setup, List.of(bar(0, 95, 102, 100))));
  }

  @Test
  void refusesMissingActiveTruncatedAndLateHistoryButAllowsScheduledClosure() {
    assertUnavailable(consumer(2, CONTINUOUS), bar(0, 98, 102, 100), bar(2, 98, 102, 100));
    assertUnavailable(consumer(2, CONTINUOUS), bar(1, 98, 102, 100, true), bar(2, 98, 102, 100));
    assertUnavailable(consumer(2, CONTINUOUS), bar(1, 98, 99, 100), bar(2, 98, 102, 100));
    assertUnavailable(consumer(3, CONTINUOUS), bar(1, 98, 102, 100), bar(2, 98, 102, 100));
    var late = consumer(2, CONTINUOUS);
    observe(late, bar(1, 98, 102, 100));
    var prior = bar(2, 98, 102, 100);
    late.process(
        new MarketSnapshot(prior.end(), List.of(new BarClosed(prior)), prior.end().plusSeconds(1)));
    assertEquals(
        "LOCATION_HISTORY_UNAVAILABLE", locationStatus(observe(late, bar(3, 97, 104, 103))));

    var closed =
        consumer(
            2,
            calendar(minute ->
                minute.isBefore(ORIGIN.plusSeconds(3600))
                    || !minute.isBefore(ORIGIN.plusSeconds(7200))));
    observe(closed, bar(0, 98, 102, 100));
    observe(closed, bar(2, 98, 102, 100));
    assertEquals("LOCATION_QUALIFIED", locationStatus(observe(closed, bar(3, 97, 104, 103))));
  }

  @Test
  void publishesExactFrozenEquilibriumWithStableCausalIdentity() {
    List<EvidenceResult> first = halfTickSetup(consumer(1, CONTINUOUS), 102);
    List<EvidenceResult> changedFuture = halfTickSetup(consumer(1, CONTINUOUS), 108);
    assertEquals(first, changedFuture);
    var location = first.getLast();
    assertEquals("100.5", location.attributes().get("eq"));
    assertEquals(location.watermark().plusSeconds(7), location.availableAt());
    assertEquals(first.getFirst().parentId(), location.parentId());
  }

  private static List<EvidenceResult> halfTickSetup(AnalysisConsumer consumer, int futureHigh) {
    observe(consumer, bar(0, 98, 102, 100));
    var setup = bar(1, 97, 104, 103);
    var evidence =
        consumer
            .process(
                new MarketSnapshot(
                    setup.end(), List.of(new BarClosed(setup)), setup.end().plusSeconds(7)))
            .evidence();
    observe(consumer, bar(2, 98, futureHigh, 100));
    return evidence;
  }

  private static void assertUnavailable(
      AnalysisConsumer consumer, CandleBar first, CandleBar prior) {
    observe(consumer, first);
    observe(consumer, prior);
    assertEquals(
        "LOCATION_HISTORY_UNAVAILABLE", locationStatus(observe(consumer, bar(3, 97, 104, 103))));
  }

  private static String locationStatus(AnalysisBatch batch) {
    return batch.evidence().getFirst().attributes().get("location");
  }

  private static AnalysisConsumer consumer(int lookback, ExchangeCalendar calendar) {
    return new AnalysisConsumer(
        new AnalysisProviderRegistry(List.of(new JadeCapAnalysisProvider(lookback, calendar)))
            .resolve());
  }

  private static AnalysisBatch observe(AnalysisConsumer consumer, CandleBar bar) {
    return consumer.process(new MarketSnapshot(bar.end(), List.of(new BarClosed(bar))));
  }

  private static CandleBar bar(int hour, int low, int high, int close) {
    return bar(hour, low, high, close, false);
  }

  private static CandleBar bar(int hour, int low, int high, int close, boolean truncated) {
    Instant start = ORIGIN.plusSeconds(hour * 3600L);
    Instant end = start.plusSeconds(3600);
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.HOUR_1,
        start,
        end,
        end,
        hour,
        BigDecimal.valueOf(100),
        BigDecimal.valueOf(high),
        BigDecimal.valueOf(low),
        BigDecimal.valueOf(close),
        1,
        truncated);
  }

  private static ExchangeCalendar calendar(Predicate<Instant> tradingMinute) {
    return new ExchangeCalendar() {
      @Override
      public String id() {
        return "SYNTHETIC";
      }

      @Override
      public String version() {
        return "1";
      }

      @Override
      public boolean isTradingMinute(Instant minute) {
        return tradingMinute.test(minute);
      }
    };
  }
}
