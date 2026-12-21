package com.melg.trading.core.strategy;

import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.EvidenceResult;
import java.util.List;
import java.util.Objects;

/** Read-only per-watermark input delivered to an enabled strategy instance. */
public record StrategyInput(
    MarketSnapshot snapshot,
    List<AnalysisResult> analysisResults,
    List<EvidenceResult> evidence,
    List<ExecutionReport> executionReports,
    boolean warmup) {
  public StrategyInput {
    Objects.requireNonNull(snapshot, "snapshot");
    Objects.requireNonNull(analysisResults, "analysisResults");
    Objects.requireNonNull(evidence, "evidence");
    Objects.requireNonNull(executionReports, "executionReports");
    analysisResults = List.copyOf(analysisResults);
    evidence = List.copyOf(evidence);
    executionReports = List.copyOf(executionReports);
  }

  public StrategyInput(
      MarketSnapshot snapshot,
      List<AnalysisResult> analysisResults,
      List<EvidenceResult> evidence,
      List<ExecutionReport> executionReports) {
    this(snapshot, analysisResults, evidence, executionReports, false);
  }
}
