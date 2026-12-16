package com.melg.trading.backtesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ReplayCoordinatorTest {
  private static final Instant T0 = Instant.parse("2026-01-15T14:30:00Z");

  @Test
  void publishesExactlyOneSnapshotPerClosingBarInReplayOrder() {
    List<MarketSnapshot> received = new ArrayList<>();
    BarSource source = () -> Stream.of(bar(T0, 1), bar(T0, 2), bar(T0, 3));

    new ReplayCoordinator().replay(source, new PassthroughBarAggregation(), received::add);

    assertEquals(
        List.of(T0.plusSeconds(60), T0.plusSeconds(120), T0.plusSeconds(180)),
        received.stream().map(MarketSnapshot::watermark).toList());
    assertEquals(3, received.size());
    received.forEach(snapshot -> assertEquals(1, snapshot.entries().size()));
  }

  @Test
  void withholdsSnapshotWhenAggregationPublishesNothing() {
    List<MarketSnapshot> received = new ArrayList<>();
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation withholdEverything = baseBar -> List.of();

    new ReplayCoordinator().replay(source, withholdEverything, received::add);

    assertTrue(received.isEmpty());
  }

  @Test
  void groupsBaseAndAggregateBarClosingAtTheSameWatermarkIntoOneSnapshot() {
    List<MarketSnapshot> received = new ArrayList<>();
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation basePlusAggregate =
        baseBar -> List.of(baseBar, aggregateClosingAt(baseBar.end()));

    new ReplayCoordinator().replay(source, basePlusAggregate, received::add);

    assertEquals(1, received.size());
    MarketSnapshot snapshot = received.get(0);
    assertEquals(T0.plusSeconds(60), snapshot.watermark());
    assertEquals(
        List.of(new BarClosed(bar(T0, 1)), new BarClosed(aggregateClosingAt(T0.plusSeconds(60)))),
        snapshot.entries());
  }

  @Test
  void takesTheWatermarkFromPublishedEntriesRatherThanTheTrigger() {
    List<MarketSnapshot> received = new ArrayList<>();
    CandleBar aggregate = aggregateClosingAt(T0.plusSeconds(120));
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation aggregation = baseBar -> List.of(aggregate);

    new ReplayCoordinator().replay(source, aggregation, received::add);

    assertEquals(1, received.size());
    assertEquals(aggregate.end(), received.getFirst().watermark());
    assertEquals(List.of(new BarClosed(aggregate)), received.getFirst().entries());
  }

  @Test
  void deliversAtLatestAvailabilityWithoutMovingLogicalTimeBackwards() {
    List<MarketSnapshot> received = new ArrayList<>();
    CandleBar first = bar(T0, 1);
    CandleBar second = bar(T0, 2);
    Instant delayedAvailability = T0.plusSeconds(180);
    CandleBar delayedAggregate = aggregateClosingAt(first.end(), delayedAvailability);
    BarSource source = () -> Stream.of(first, second);
    BarAggregation aggregation =
        baseBar -> baseBar.equals(first) ? List.of(first, delayedAggregate) : List.of(second);

    new ReplayCoordinator().replay(source, aggregation, received::add);

    assertEquals(
        List.of(first.end(), second.end()),
        received.stream().map(MarketSnapshot::watermark).toList());
    assertEquals(
        List.of(delayedAvailability, delayedAvailability),
        received.stream().map(MarketSnapshot::publishedAt).toList());
    assertEquals(
        List.of(new BarClosed(first), new BarClosed(delayedAggregate)),
        received.getFirst().entries());
  }

  @Test
  void rejectsABatchWithDifferentCloseInstantsBeforeDelivery() {
    List<MarketSnapshot> received = new ArrayList<>();
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation aggregation =
        baseBar -> List.of(baseBar, aggregateClosingAt(baseBar.end().plusSeconds(60)));

    assertThrows(
        IllegalArgumentException.class,
        () -> new ReplayCoordinator().replay(source, aggregation, received::add));
    assertTrue(received.isEmpty());
  }

  @Test
  void deliversSynchronouslySoASnapshotIsNeverDeliveredBeforeItsTriggerBar() {
    List<String> trace = new ArrayList<>();
    BarSource source =
        () -> Stream.of(bar(T0, 1)).peek(bar -> trace.add("source-emitted:" + bar.end()));
    BarAggregation passThrough =
        baseBar -> {
          trace.add("aggregation-accepted:" + baseBar.end());
          return List.of(baseBar);
        };
    com.melg.trading.core.MarketSnapshotListener listener =
        snapshot -> trace.add("snapshot-delivered:" + snapshot.watermark());

    new ReplayCoordinator().replay(source, passThrough, listener);

    assertEquals(
        List.of(
            "source-emitted:" + T0.plusSeconds(60),
            "aggregation-accepted:" + T0.plusSeconds(60),
            "snapshot-delivered:" + T0.plusSeconds(60)),
        trace);
  }

  @Test
  void callsFinishAfterTheStreamIsFullyConsumed() {
    List<String> trace = new ArrayList<>();
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation tracking =
        new BarAggregation() {
          @Override
          public List<CandleBar> accept(CandleBar baseBar) {
            trace.add("accept");
            return List.of(baseBar);
          }

          @Override
          public void finish() {
            trace.add("finish");
          }
        };

    new ReplayCoordinator().replay(source, tracking, snapshot -> {});

    assertEquals(List.of("accept", "finish"), trace);
  }

  @Test
  void propagatesAFailureFromFinish() {
    BarSource source = () -> Stream.of(bar(T0, 1));
    BarAggregation failingFinish =
        new BarAggregation() {
          @Override
          public List<CandleBar> accept(CandleBar baseBar) {
            return List.of(baseBar);
          }

          @Override
          public void finish() {
            throw new IllegalStateException("missing trailing minutes");
          }
        };

    IllegalStateException failure =
        assertThrows(
            IllegalStateException.class,
            () -> new ReplayCoordinator().replay(source, failingFinish, snapshot -> {}));

    assertTrue(failure.getMessage().contains("missing trailing minutes"));
  }

  @Test
  void rejectsNullCollaborators() {
    ReplayCoordinator coordinator = new ReplayCoordinator();
    BarSource source = () -> Stream.empty();
    assertThrows(
        NullPointerException.class,
        () -> coordinator.replay(null, new PassthroughBarAggregation(), snapshot -> {}));
    assertThrows(
        NullPointerException.class, () -> coordinator.replay(source, null, snapshot -> {}));
    assertThrows(
        NullPointerException.class,
        () -> coordinator.replay(source, new PassthroughBarAggregation(), null));
  }

  private interface MarketSnapshotListenerTracking
      extends com.melg.trading.core.MarketSnapshotListener {}

  private static CandleBar bar(Instant base, long sequence) {
    Instant end = base.plusSeconds(60 * sequence);
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        end,
        sequence,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        1L,
        false);
  }

  private static CandleBar aggregateClosingAt(Instant close) {
    return aggregateClosingAt(close, close);
  }

  private static CandleBar aggregateClosingAt(Instant close, Instant availableAt) {
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_5,
        close.minusSeconds(300),
        close,
        availableAt,
        99L,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        5L,
        false);
  }
}
