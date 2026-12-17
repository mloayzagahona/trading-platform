package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Read-only mark-to-market ledger state at one logical watermark. */
public record LedgerSnapshot(
    Instant watermark,
    BigDecimal cash,
    BigDecimal realizedNetPnl,
    BigDecimal unrealizedGrossPnl,
    BigDecimal feesCumulative,
    BigDecimal spreadCumulative,
    BigDecimal equity,
    int openPositions) {
  public LedgerSnapshot {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(cash, "cash");
    Objects.requireNonNull(realizedNetPnl, "realizedNetPnl");
    Objects.requireNonNull(unrealizedGrossPnl, "unrealizedGrossPnl");
    Objects.requireNonNull(feesCumulative, "feesCumulative");
    Objects.requireNonNull(spreadCumulative, "spreadCumulative");
    Objects.requireNonNull(equity, "equity");
    if (openPositions < 0) {
      throw new IllegalArgumentException("openPositions must not be negative");
    }
  }
}
