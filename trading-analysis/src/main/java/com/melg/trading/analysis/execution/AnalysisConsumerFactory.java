package com.melg.trading.analysis.execution;

import com.melg.trading.analysis.registry.AnalysisPlan;
import java.util.Objects;

/** Factory creating isolated analysis consumers for individual replay runs. */
public final class AnalysisConsumerFactory {
  private final AnalysisPlan plan;

  public AnalysisConsumerFactory(AnalysisPlan plan) {
    this.plan = Objects.requireNonNull(plan, "plan");
  }

  public AnalysisConsumer create() {
    return new AnalysisConsumer(plan);
  }
}
