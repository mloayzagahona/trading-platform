package com.melg.trading.app;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Test-only independent strategy proving the P3 SPI: long-only M1 close crossing from below a
 * configured threshold, with no analysis capability dependency and no TTFM state.
 */
final class SyntheticCrossStrategyProvider implements StrategyProviderFactory {
  static final String PROFILE_ID = "SYNTHETIC_M1_CROSS";
  static final String CONTRACT_ID = "MNQ-SYNTHETIC";
  private final BigDecimal threshold;
  private final int priority;

  SyntheticCrossStrategyProvider(String threshold, int priority) {
    this.threshold = new BigDecimal(threshold);
    this.priority = priority;
  }

  @Override
  public StrategyProfileDescriptor descriptor() {
    return new StrategyProfileDescriptor(
        PROFILE_ID, "1", StrategyApi.CURRENT, priority, java.util.Set.of());
  }

  @Override
  public StrategyInstance createInstance() {
    return new CrossInstance(threshold, PROFILE_ID);
  }

  private static final class CrossInstance implements StrategyInstance {
    private final BigDecimal threshold;
    private final String profileId;
    private BigDecimal previousClose;
    private boolean emitted;

    CrossInstance(BigDecimal threshold, String profileId) {
      this.threshold = threshold;
      this.profileId = profileId;
    }

    @Override
    public StrategyOutcome onSnapshot(com.melg.trading.core.strategy.StrategyInput input) {
      List<CandleBar> m1 =
          input.snapshot().entries().stream()
              .map(entry -> entry.bar())
              .filter(bar -> bar.timeframe() == Timeframe.MINUTE_1 && !bar.truncated())
              .toList();
      var decisions = new ArrayList<StrategyDecision>();
      var intents = new ArrayList<TradeIntent>();
      for (CandleBar bar : m1) {
        if (!emitted
            && previousClose != null
            && previousClose.compareTo(threshold) < 0
            && bar.close().compareTo(threshold) >= 0) {
          BigDecimal entry = bar.close();
          BigDecimal stop = entry.subtract(new BigDecimal("0.50"));
          BigDecimal target = entry.add(new BigDecimal("1.00"));
          var intent =
              new TradeIntent(
                  "intent:" + profileId + ":" + bar.end(),
                  profileId,
                  CONTRACT_ID,
                  Direction.LONG,
                  "RESTING_STOP",
                  entry,
                  stop,
                  target,
                  1,
                  input.snapshot().watermark(),
                  input.snapshot().watermark().plus(Duration.ofHours(1)),
                  "setup:" + profileId + ":" + bar.end(),
                  List.of());
          intents.add(intent);
          decisions.add(
              new StrategyDecision(
                  profileId + ":" + input.snapshot().watermark() + ":1",
                  input.snapshot().watermark(),
                  profileId,
                  StrategyState.IDLE,
                  StrategyState.ENTRY_ARMED,
                  "INTENT_ARMED",
                  "threshold cross",
                  List.of(),
                  null));
          emitted = true;
        }
        previousClose = bar.close();
      }
      return new StrategyOutcome(
          List.copyOf(decisions), List.copyOf(intents), List.of(), List.of());
    }
  }
}
