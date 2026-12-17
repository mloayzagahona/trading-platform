package com.melg.trading.core.analysis;

import com.melg.trading.core.MarketSnapshot;
import java.util.List;
import java.util.Objects;

/** Complete post-analysis snapshot delivery: numeric results and additive typed evidence. */
public record AnalysisBatch(
    MarketSnapshot snapshot, List<AnalysisResult> results, List<EvidenceResult> evidence) {
  public AnalysisBatch {
    Objects.requireNonNull(snapshot, "snapshot");
    Objects.requireNonNull(results, "results");
    Objects.requireNonNull(evidence, "evidence");
    results = List.copyOf(results);
    evidence = List.copyOf(evidence);
    for (EvidenceResult item : evidence) {
      if (!item.watermark().equals(snapshot.watermark())
          || item.availableAt().isAfter(snapshot.publishedAt())) {
        throw new IllegalArgumentException("evidence must belong to the snapshot and be available");
      }
    }
  }
}
