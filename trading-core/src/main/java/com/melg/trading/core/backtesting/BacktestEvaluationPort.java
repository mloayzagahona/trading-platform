package com.melg.trading.core.backtesting;

import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import java.util.List;
import java.util.Set;

/** JDK-only application port used by the backtesting phase loop around analysis and strategy. */
public interface BacktestEvaluationPort {
  /** Delivers the unchanged P1 snapshot to ordinary snapshot listeners. */
  void onSnapshot(MarketSnapshot snapshot);

  /** Evaluates the analysis DAG for the same snapshot. */
  AnalysisBatch analyze(MarketSnapshot snapshot);

  /** Evaluates enabled strategies with queued reports and the live exposure view. */
  StrategyEvaluationBatch evaluateStrategies(
      AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts);

  /**
   * Evaluates strategies while identifying warmup snapshots. Warmup still advances causal state,
   * but it cannot submit entries, protective requests, or target modifications.
   */
  default StrategyEvaluationBatch evaluateStrategies(
      AnalysisBatch analysis,
      List<ExecutionReport> reports,
      Set<String> exposedContracts,
      boolean warmup) {
    return evaluateStrategies(analysis, reports, exposedContracts);
  }
}
