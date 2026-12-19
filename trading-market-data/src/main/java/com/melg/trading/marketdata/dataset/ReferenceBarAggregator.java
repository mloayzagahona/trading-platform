package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.MinuteBar;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** Exact OHLCV reduction for one closed reference bucket. */
final class ReferenceBarAggregator {
  private ReferenceBarAggregator() {}

  static BucketBar reduce(Definition definition, List<MinuteBar> bars) {
    List<MinuteBar> ordered =
        bars.stream().sorted(Comparator.comparing(MinuteBar::barStart)).toList();
    MinuteBar first = ordered.getFirst();
    MinuteBar last = ordered.getLast();
    BigDecimal high = ordered.getFirst().high();
    BigDecimal low = ordered.getFirst().low();
    long volume = 0;
    BigDecimal dollarVolume = BigDecimal.ZERO;
    Long tradeCount = 0L;
    boolean dollarVolumeMissing = false;
    boolean tradeCountMissing = false;
    for (MinuteBar bar : ordered) {
      if (bar.high().compareTo(high) > 0) {
        high = bar.high();
      }
      if (bar.low().compareTo(low) < 0) {
        low = bar.low();
      }
      volume = checkedAdd(volume, bar.volume());
      if (bar.dollarVolume() == null) {
        dollarVolumeMissing = true;
      } else if (!dollarVolumeMissing) {
        dollarVolume = dollarVolume.add(bar.dollarVolume());
      }
      if (bar.tradeCount() == null) {
        tradeCountMissing = true;
      } else if (!tradeCountMissing) {
        tradeCount = checkedAdd(tradeCount, bar.tradeCount());
      }
    }
    return new BucketBar(
        definition.key(),
        definition.actualEnd(),
        first.open(),
        high,
        low,
        last.close(),
        volume,
        dollarVolumeMissing ? null : dollarVolume,
        tradeCountMissing ? null : tradeCount);
  }

  private static long checkedAdd(long left, long right) {
    try {
      return Math.addExact(left, right);
    } catch (ArithmeticException exception) {
      throw ReferenceSupport.invalid("aggregate integer sum overflow");
    }
  }
}
