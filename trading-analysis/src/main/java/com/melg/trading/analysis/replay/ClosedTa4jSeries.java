package com.melg.trading.analysis.replay;

import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/** Exact closed-bar adapter for one contract and one snapshot frame. */
final class ClosedTa4jSeries {
  private static final NumFactory NUM_FACTORY =
      DecimalNumFactory.getInstance(new MathContext(34, RoundingMode.HALF_EVEN));

  private final String contractId;
  private final MarketFrame frame;
  private final BarSeries series;

  ClosedTa4jSeries(String contractId, MarketFrame frame) {
    if (contractId == null || contractId.isBlank()) {
      throw invalid("contract is required");
    }
    this.contractId = contractId;
    this.frame = Objects.requireNonNull(frame, "frame");
    this.series =
        new BaseBarSeriesBuilder()
            .withName(contractId + ":" + frame.name())
            .withNumFactory(NUM_FACTORY)
            .build();
  }

  int append(SnapshotBar bar, Instant asOf) {
    return add(bar, asOf, false);
  }

  int seed(SnapshotBar bar, Instant asOf) {
    return add(bar, asOf, true);
  }

  Bar bar(int index) {
    return series.getBar(index);
  }

  BigDecimal averageClose(int period, int index) {
    if (period <= 0 || index < 0 || index >= series.getBarCount()) {
      throw invalid("indicator range is invalid");
    }
    return new SMAIndicator(new ClosePriceIndicator(series), period)
        .getValue(index)
        .bigDecimalValue();
  }

  int count() {
    return series.getBarCount();
  }

  private int add(SnapshotBar bar, Instant asOf, boolean seed) {
    Objects.requireNonNull(bar, "bar");
    Objects.requireNonNull(asOf, "asOf");
    if (!contractId.equals(bar.contractId()) || frame != bar.frame()) {
      throw invalid("bar does not belong to this series");
    }
    if (bar.availability().isAfter(asOf)) {
      throw invalid("bar is not available at this asOf");
    }
    Duration period = Duration.between(bar.start(), bar.availability());
    if (!period.isPositive()) {
      throw invalid("bar has a non-positive period");
    }
    boolean allowed = seed ? seedEligible(bar) : strictEligible(bar);
    if (!allowed) {
      throw invalid("bar is not eligible for this series");
    }
    if (series.getBarCount() > 0) {
      Bar last = series.getLastBar();
      if (bar.start().isBefore(last.getEndTime())
          || !bar.availability().isAfter(last.getEndTime())) {
        throw invalid("bar is out of chronological order");
      }
    }
    Num open = exact(bar.open());
    Num high = exact(bar.high());
    Num low = exact(bar.low());
    Num close = exact(bar.close());
    Num volume = exact(BigDecimal.valueOf(bar.volume()));
    Num amount = bar.dollarVolume() == null ? null : exact(bar.dollarVolume());
    var builder =
        series
            .barBuilder()
            .timePeriod(period)
            .beginTime(bar.start())
            .endTime(bar.availability())
            .openPrice(open)
            .highPrice(high)
            .lowPrice(low)
            .closePrice(close)
            .volume(volume);
    if (amount != null) {
      builder.amount(amount);
    }
    if (bar.tradeCount() != null) {
      builder.trades(bar.tradeCount());
    }
    builder.add();
    return series.getBarCount() - 1;
  }

  private static boolean strictEligible(SnapshotBar bar) {
    return bar.quality() == Quality.COMPLETE && bar.eligibility().eligible();
  }

  private static boolean seedEligible(SnapshotBar bar) {
    return bar.quality() == Quality.COMPLETE
        && (bar.eligibility().eligible() || "INACTIVE_CONTRACT".equals(bar.eligibility().reason()));
  }

  private static Num exact(BigDecimal value) {
    Num converted = NUM_FACTORY.numOf(value.toPlainString());
    if (converted.bigDecimalValue().compareTo(value) != 0) {
      throw invalid("value cannot be represented exactly");
    }
    return converted;
  }

  private static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_SNAPSHOT_INVALID", reason);
  }
}
