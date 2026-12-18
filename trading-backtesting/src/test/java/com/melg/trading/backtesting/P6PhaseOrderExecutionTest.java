package com.melg.trading.backtesting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies execution is bracketed by observer delivery and analysis/strategy evaluation. */
class P6PhaseOrderExecutionTest {
  @Test
  void executionMarkerOccursBetweenObserverAndAnalysisStrategy(@TempDir Path temporary) {
    Instant end = Instant.parse("2026-03-09T14:01:00Z");
    MarketSnapshot snapshot =
        BacktestingFixtures.snapshot(BacktestingFixtures.bar(end, "21499.00"));
    var trace = new ArrayList<String>();
    BacktestEvaluationPort port =
        new BacktestEvaluationPort() {
          @Override
          public void onSnapshot(MarketSnapshot received) {
            trace.add("observer");
          }

          @Override
          public AnalysisBatch analyze(MarketSnapshot received) {
            trace.add("analysis");
            return new AnalysisBatch(received, List.of(), List.of());
          }

          @Override
          public StrategyEvaluationBatch evaluateStrategies(
              AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts) {
            trace.add("strategy");
            return new StrategyEvaluationBatch(
                analysis.snapshot().watermark(),
                List.of(),
                new ArbitrationResult(List.of()),
                List.of());
          }
        };

    BacktestRun run = new BacktestRun(BacktestingFixtures.request(temporary), port, trace::add);
    run.onSnapshot(snapshot);

    assertEquals(List.of("observer", "execution", "analysis", "strategy"), trace);
  }
}
