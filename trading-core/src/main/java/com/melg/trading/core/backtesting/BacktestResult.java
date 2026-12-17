package com.melg.trading.core.backtesting;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Complete observable result of one successful P4 backtest run. */
public record BacktestResult(
    Path runDirectory,
    String canonicalHash,
    int signalCount,
    int rejectedSignalCount,
    int orderCount,
    BacktestMetrics metrics,
    List<SimulatedOrder> orders,
    List<Fill> fills,
    List<TradeRecord> trades,
    OpenPosition openPosition,
    List<EquityPoint> equityCurve,
    List<JournalEvent> events) {
  public BacktestResult {
    Objects.requireNonNull(runDirectory, "runDirectory");
    Objects.requireNonNull(canonicalHash, "canonicalHash");
    if (!canonicalHash.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("canonicalHash must be a lowercase SHA-256 hex digest");
    }
    if (signalCount < 0 || rejectedSignalCount < 0 || orderCount < 0) {
      throw new IllegalArgumentException("counts must not be negative");
    }
    Objects.requireNonNull(metrics, "metrics");
    Objects.requireNonNull(orders, "orders");
    Objects.requireNonNull(fills, "fills");
    Objects.requireNonNull(trades, "trades");
    Objects.requireNonNull(equityCurve, "equityCurve");
    Objects.requireNonNull(events, "events");
    orders = List.copyOf(orders);
    fills = List.copyOf(fills);
    trades = List.copyOf(trades);
    equityCurve = List.copyOf(equityCurve);
    events = List.copyOf(events);
  }
}
