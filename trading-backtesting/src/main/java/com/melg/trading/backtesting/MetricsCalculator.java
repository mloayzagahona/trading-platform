package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestMetrics;
import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.backtesting.TradeRecord;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Computes closed-trade metrics, drawdown, cost attribution, and explicit null reasons. */
final class MetricsCalculator {
  static final String NO_CLOSED_TRADES = "NO_CLOSED_TRADES";
  static final String NO_LOSING_TRADES = "NO_LOSING_TRADES";

  private MetricsCalculator() {}

  static BacktestMetrics calculate(
      BacktestConfiguration config,
      List<TradeRecord> trades,
      List<EquityPoint> equityCurve,
      OpenPosition openPosition,
      TradingLedger ledger) {
    int count = trades.size();
    BigDecimal gross = Monetary.ZERO_MONEY;
    BigDecimal net = Monetary.ZERO_MONEY;
    BigDecimal wins = Monetary.ZERO_MONEY;
    BigDecimal losses = Monetary.ZERO_MONEY;
    BigDecimal expectancySum = BigDecimal.ZERO;
    for (TradeRecord trade : trades) {
      gross = Monetary.money(gross.add(trade.grossPnl()));
      net = Monetary.money(net.add(trade.netPnl()));
      if (trade.netPnl().signum() > 0) {
        wins = Monetary.money(wins.add(trade.netPnl()));
      } else if (trade.netPnl().signum() < 0) {
        losses = Monetary.money(losses.add(trade.netPnl().abs()));
      }
      expectancySum =
          expectancySum.add(trade.netPnl().divide(trade.plannedRisk(), 12, RoundingMode.HALF_UP));
    }

    BigDecimal winRate = null;
    String winRateReason = null;
    if (count == 0) {
      winRateReason = NO_CLOSED_TRADES;
    } else {
      long winners = trades.stream().filter(t -> t.netPnl().signum() > 0).count();
      winRate =
          Monetary.ratio(
              BigDecimal.valueOf(winners)
                  .divide(BigDecimal.valueOf(count), 12, RoundingMode.HALF_UP));
    }

    BigDecimal profitFactor = null;
    String profitFactorReason = null;
    if (count == 0) {
      profitFactorReason = NO_CLOSED_TRADES;
    } else if (losses.signum() == 0) {
      profitFactorReason = NO_LOSING_TRADES;
    } else {
      profitFactor =
          wins.divide(losses, 12, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP);
      profitFactor = Monetary.money(profitFactor);
    }

    BigDecimal expectancy = null;
    String expectancyReason = null;
    if (count == 0) {
      expectancyReason = NO_CLOSED_TRADES;
    } else {
      expectancy =
          Monetary.ratio(expectancySum.divide(BigDecimal.valueOf(count), 12, RoundingMode.HALF_UP));
    }

    BigDecimal maxDrawdown = Monetary.ZERO_MONEY;
    BigDecimal maxDrawdownPercent = Monetary.ZERO_PERCENT;
    for (EquityPoint point : equityCurve) {
      if (point.drawdown().compareTo(maxDrawdown) > 0) {
        maxDrawdown = point.drawdown();
      }
      if (point.drawdownPercent().compareTo(maxDrawdownPercent) > 0) {
        maxDrawdownPercent = point.drawdownPercent();
      }
    }
    BigDecimal finalEquity =
        equityCurve.isEmpty() ? Monetary.money(config.initialCapital()) : ledger.lastEquity();
    return new BacktestMetrics(
        count,
        gross,
        net,
        winRate,
        winRateReason,
        profitFactor,
        profitFactorReason,
        expectancy,
        expectancyReason,
        maxDrawdown,
        maxDrawdownPercent,
        ledger.feesCumulative(),
        ledger.spreadCumulative(),
        ledger.slippageCumulative(),
        ledger.cash(),
        finalEquity,
        openPosition);
  }
}
