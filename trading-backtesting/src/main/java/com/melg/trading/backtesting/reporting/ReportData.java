package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.backtesting.BacktestMetrics;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.Fill;
import com.melg.trading.core.backtesting.JournalEvent;
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.backtesting.TradeRecord;
import java.util.List;

/** Complete logical report input used to render artifacts and compute the canonical hash. */
public record ReportData(
    BacktestRequest request,
    List<SignalRow> signals,
    List<RejectedSignalRow> rejectedSignals,
    List<SimulatedOrder> orders,
    List<Fill> fills,
    List<TradeRecord> trades,
    OpenPosition openPosition,
    List<EquityPoint> equityCurve,
    List<JournalEvent> events,
    BacktestMetrics metrics) {
  public ReportData {
    signals = List.copyOf(signals);
    rejectedSignals = List.copyOf(rejectedSignals);
    orders = List.copyOf(orders);
    fills = List.copyOf(fills);
    trades = List.copyOf(trades);
    equityCurve = List.copyOf(equityCurve);
    events = List.copyOf(events);
  }
}
