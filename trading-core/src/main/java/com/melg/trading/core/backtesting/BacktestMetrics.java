package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.util.Objects;

/** Published performance metrics with explicit null reasons where undefined. */
public record BacktestMetrics(
    int closedTradeCount,
    BigDecimal grossPnl,
    BigDecimal netPnl,
    BigDecimal winRate,
    String winRateNullReason,
    BigDecimal profitFactor,
    String profitFactorNullReason,
    BigDecimal netExpectancyR,
    String netExpectancyNullReason,
    BigDecimal maxDrawdown,
    BigDecimal maxDrawdownPercent,
    BigDecimal fees,
    BigDecimal spreadCost,
    BigDecimal slippageCost,
    BigDecimal finalCash,
    BigDecimal finalEquity,
    OpenPosition openPosition) {
  public BacktestMetrics {
    if (closedTradeCount < 0) {
      throw new IllegalArgumentException("closedTradeCount must not be negative");
    }
    Objects.requireNonNull(grossPnl, "grossPnl");
    Objects.requireNonNull(netPnl, "netPnl");
    Objects.requireNonNull(maxDrawdown, "maxDrawdown");
    Objects.requireNonNull(maxDrawdownPercent, "maxDrawdownPercent");
    Objects.requireNonNull(fees, "fees");
    Objects.requireNonNull(spreadCost, "spreadCost");
    Objects.requireNonNull(slippageCost, "slippageCost");
    Objects.requireNonNull(finalCash, "finalCash");
    Objects.requireNonNull(finalEquity, "finalEquity");
  }
}
