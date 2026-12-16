package com.melg.trading.analysis.registry;

import com.melg.trading.core.analysis.AnalysisProviderFactory;
import java.util.List;

/** Immutable dependency-ordered provider plan. */
public record AnalysisPlan(List<AnalysisProviderFactory> providers) {
  public AnalysisPlan {
    providers = List.copyOf(providers);
  }
}
