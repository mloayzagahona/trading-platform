package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** One mark-to-market equity point at a watermark's `1m` close. */
public record EquityPoint(
    Instant watermark,
    BigDecimal cash,
    BigDecimal realizedNetPnl,
    BigDecimal unrealizedGrossPnl,
    BigDecimal feesCumulative,
    BigDecimal spreadCumulative,
    BigDecimal equity,
    BigDecimal peakEquity,
    BigDecimal drawdown,
    BigDecimal drawdownPercent,
    int openPositions) {
  public EquityPoint {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(cash, "cash");
    Objects.requireNonNull(realizedNetPnl, "realizedNetPnl");
    Objects.requireNonNull(unrealizedGrossPnl, "unrealizedGrossPnl");
    Objects.requireNonNull(feesCumulative, "feesCumulative");
    Objects.requireNonNull(spreadCumulative, "spreadCumulative");
    Objects.requireNonNull(equity, "equity");
    Objects.requireNonNull(peakEquity, "peakEquity");
    Objects.requireNonNull(drawdown, "drawdown");
    Objects.requireNonNull(drawdownPercent, "drawdownPercent");
    if (openPositions < 0) {
      throw new IllegalArgumentException("openPositions must not be negative");
    }
  }
}
