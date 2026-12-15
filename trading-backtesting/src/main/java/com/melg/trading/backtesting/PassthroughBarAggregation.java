package com.melg.trading.backtesting;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.CandleBar;
import java.util.List;

/**
 * Publishes every accepted base bar unchanged. Used when no aggregation timeframes are configured,
 * such as the in-memory P0 smoke fixture.
 */
public final class PassthroughBarAggregation implements BarAggregation {
  @Override
  public List<CandleBar> accept(CandleBar baseBar) {
    return List.of(baseBar);
  }
}
