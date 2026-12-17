package com.melg.trading.strategies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.ArbitrationDecision;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.StrategyState;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StrategyEngineTest {
  private static final Instant TIME = Instant.parse("2026-03-09T14:00:00Z");

  @Test
  void createsFreshInstancesPerEngineAndSeparatesProtectiveRequests() {
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    var factory =
        new StrategyProviderFactory() {
          @Override
          public StrategyProfileDescriptor descriptor() {
            return new StrategyProfileDescriptor("profile", "1", StrategyApi.CURRENT, 0, Set.of());
          }

          @Override
          public StrategyInstance createInstance() {
            int run = calls.incrementAndGet();
            return input ->
                new StrategyOutcome(
                    List.of(
                        new StrategyDecision(
                            "d-" + run,
                            input.snapshot().watermark(),
                            "profile",
                            StrategyState.IDLE,
                            StrategyState.DONE,
                            "TRANSITION",
                            "run " + run,
                            List.of(),
                            null)),
                    List.of(),
                    List.of(
                        new ProtectiveRequest(
                            "req-" + run,
                            "profile",
                            "MNQ",
                            ProtectiveAction.EXIT_POSITION,
                            "i1",
                            input.snapshot().watermark(),
                            "flatten")),
                    List.of());
          }
        };
    var plan =
        new StrategyPlan(
            List.of(new EnabledStrategy(factory.descriptor(), factory)),
            java.util.Map.of(),
            List.of("2"),
            List.of());
    var arbiter = new SameWatermarkArbiter();
    var first = new StrategyEngine(plan, arbiter).evaluate(input(), Set.of());
    var second = new StrategyEngine(plan, arbiter).evaluate(input(), Set.of());
    assertEquals(2, calls.get());
    assertEquals("run 1", first.evaluations().getFirst().outcome().decisions().getFirst().reason());
    assertEquals(
        "run 2", second.evaluations().getFirst().outcome().decisions().getFirst().reason());
    assertEquals(1, first.protectiveRequests().size());
    assertTrue(first.arbitration().decisions().isEmpty());
  }

  @Test
  void strategyExceptionFailsWithProfileAndWatermark() {
    var throwing =
        new StrategyProviderFactory() {
          @Override
          public StrategyProfileDescriptor descriptor() {
            return new StrategyProfileDescriptor("boom", "1", StrategyApi.CURRENT, 0, Set.of());
          }

          @Override
          public StrategyInstance createInstance() {
            return input -> {
              throw new IllegalStateException("fixture failure");
            };
          }
        };
    var plan =
        new StrategyPlan(
            List.of(new EnabledStrategy(throwing.descriptor(), throwing)),
            java.util.Map.of(),
            List.of("2"),
            List.of());
    var failure =
        assertThrows(
            IllegalStateException.class,
            () -> new StrategyEngine(plan, new SameWatermarkArbiter()).evaluate(input(), Set.of()));
    assertTrue(failure.getMessage().contains("strategy profile=boom"));
    assertTrue(failure.getMessage().contains("watermark=" + TIME));
  }

  @Test
  void evaluatesAllProfilesThenArbitratesOpposingEntries() {
    var longProvider =
        providerReturning(
            "long", "long-profile", 1, "i1", com.melg.trading.core.strategy.Direction.LONG);
    var shortProvider =
        providerReturning(
            "short", "short-profile", 0, "i2", com.melg.trading.core.strategy.Direction.SHORT);
    var plan =
        new StrategyPlan(
            List.of(
                new EnabledStrategy(longProvider.descriptor(), longProvider),
                new EnabledStrategy(shortProvider.descriptor(), shortProvider)),
            java.util.Map.of(),
            List.of("2"),
            List.of());
    var batch = new StrategyEngine(plan, new SameWatermarkArbiter()).evaluate(input(), Set.of());
    assertEquals(
        2, batch.evaluations().stream().map(ProfileEvaluation::profileId).distinct().count());
    assertEquals(2, batch.arbitration().decisions().size());
    assertTrue(
        batch.arbitration().decisions().stream()
            .map(ArbitrationDecision::status)
            .allMatch(status -> status == ArbitrationStatus.REJECTED_OPPOSING_BATCH));
  }

  private static StrategyProviderFactory providerReturning(
      String profile,
      String name,
      int priority,
      String intentId,
      com.melg.trading.core.strategy.Direction direction) {
    var descriptor =
        new StrategyProfileDescriptor(profile, "1", StrategyApi.CURRENT, priority, Set.of());
    return new StrategyProviderFactory() {
      @Override
      public StrategyProfileDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public StrategyInstance createInstance() {
        return input -> {
          BigDecimal entry = new BigDecimal("21500.00");
          BigDecimal stop =
              direction == com.melg.trading.core.strategy.Direction.LONG
                  ? new BigDecimal("21498.00")
                  : new BigDecimal("21502.00");
          BigDecimal target =
              direction == com.melg.trading.core.strategy.Direction.LONG
                  ? new BigDecimal("21504.00")
                  : new BigDecimal("21496.00");
          var intent =
              new com.melg.trading.core.strategy.TradeIntent(
                  intentId,
                  profile,
                  "MNQ",
                  direction,
                  "RESTING_STOP",
                  entry,
                  stop,
                  target,
                  1,
                  input.snapshot().watermark(),
                  input.snapshot().watermark().plusSeconds(3600),
                  "setup-" + intentId,
                  List.of());
          return new StrategyOutcome(List.of(), List.of(intent), List.of(), List.of());
        };
      }
    };
  }

  private static StrategyInput input() {
    var bar =
        new CandleBar(
            "MNQ",
            Timeframe.MINUTE_1,
            TIME.minusSeconds(60),
            TIME,
            TIME,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    return new StrategyInput(
        new MarketSnapshot(TIME, List.of(new BarClosed(bar))), List.of(), List.of(), List.of());
  }
}
