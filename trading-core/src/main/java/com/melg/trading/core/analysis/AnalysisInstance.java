package com.melg.trading.core.analysis;

import com.melg.trading.core.MarketSnapshot;
import java.util.List;
import java.util.Map;

/** Per-run analysis state, receiving read-only results from the same snapshot. */
@FunctionalInterface
public interface AnalysisInstance {
  List<AnalysisResult> onSnapshot(
      MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults);

  /**
   * Additive typed evidence emitted alongside the numeric result batch. Defaults to none so P2
   * providers and lambda fixtures remain valid.
   */
  default List<EvidenceResult> evidenceOnSnapshot(
      MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults) {
    return List.of();
  }
}
