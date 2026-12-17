package com.melg.trading.backtesting;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RunProvenance;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

final class BacktestingFixtures {
  static final Instant T0 = Instant.parse("2026-03-09T14:00:00Z");
  static final String CONTRACT = "MNQ-SYNTHETIC";
  static final String PROFILE = "TTFM_2027_POC_FIXED_H4_M15";
  static final String HASH = "a".repeat(64);

  private BacktestingFixtures() {}

  static BacktestConfiguration config() {
    return config(new BigDecimal("0.40"), 1, 1, null);
  }

  static BacktestConfiguration config(BigDecimal cap) {
    return config(new BigDecimal("0.40"), 1, 1, cap);
  }

  static BacktestConfiguration config(
      BigDecimal fee, int slippageTicks, int spreadTicks, BigDecimal cap) {
    return new BacktestConfiguration(
        new BigDecimal("10000.00"),
        1,
        1,
        1,
        fee,
        slippageTicks,
        spreadTicks,
        BacktestConfiguration.TRADE_PRICE_PROXY,
        BacktestConfiguration.STOP_FIRST,
        BacktestConfiguration.STRICT_TRADE_THROUGH,
        BacktestConfiguration.MARK_OPEN_AND_FLAG,
        BacktestConfiguration.REJECT_OPPOSING,
        cap);
  }

  static InstrumentFacts instrument() {
    return new InstrumentFacts(
        CONTRACT, "MNQ", "NQ", new BigDecimal("0.25"), new BigDecimal("2.00"), "USD");
  }

  static BacktestRequest request(Path parent) {
    return new BacktestRequest(
        config(),
        instrument(),
        new InputIdentities(HASH, HASH, HASH, "MNQ-P4-SYNTHETIC-v1"),
        "semantic=1\nbacktesting.quantity=1",
        new RunProvenance(
            List.of(PROFILE),
            List.of("2"),
            List.of("1"),
            Map.of("ttfm.bias.v1", "ttfm-detectors"),
            "0.1.0"),
        parent);
  }

  static CandleBar bar(Instant end, String open, String high, String low, String close) {
    return bar(end, open, high, low, close, end);
  }

  static CandleBar bar(
      Instant end, String open, String high, String low, String close, Instant availableAt) {
    return new CandleBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        availableAt,
        end.getEpochSecond(),
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        1,
        false);
  }

  static CandleBar bar(Instant end, String price) {
    return bar(end, price, price, price, price);
  }

  static MarketSnapshot snapshot(CandleBar... bars) {
    if (bars.length == 0) {
      throw new IllegalArgumentException("at least one bar required");
    }
    Instant watermark = bars[0].end();
    return new MarketSnapshot(
        watermark, java.util.Arrays.stream(bars).map(BarClosed::new).toList());
  }

  static TradeIntent intent(
      String intentId,
      Direction direction,
      String policy,
      String entry,
      String stop,
      String target,
      Instant availableAt,
      Instant expiresAt) {
    return new TradeIntent(
        intentId,
        PROFILE,
        CONTRACT,
        direction,
        policy,
        new BigDecimal(entry),
        new BigDecimal(stop),
        new BigDecimal(target),
        1,
        availableAt,
        expiresAt,
        "setup:" + intentId,
        List.of("ev1", "ev2"));
  }

  static TradeIntent longStop(String id) {
    return intent(
        id,
        Direction.LONG,
        "RESTING_STOP",
        "21500.00",
        "21498.00",
        "21504.00",
        T0,
        T0.plusSeconds(3600));
  }

  static TradeIntent longMarket(String id, String entry, String stop, String target) {
    return intent(id, Direction.LONG, "MARKET", entry, stop, target, T0, T0.plusSeconds(3600));
  }
}
