package com.melg.trading.core.strategy;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.analysis.CapabilityId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Strategy-side evidence assessment: distinguishes insufficient history, evaluated with no match,
 * and a valid match with its retained lineage.
 */
public record StrategyEvidenceObservation(
    CapabilityId capabilityId,
    EvidenceClassification classification,
    String evidenceId,
    Instant availableAt,
    List<CandleBar> sourceBars,
    String parentId,
    String generationId,
    Instant validUntil) {
  public StrategyEvidenceObservation {
    Objects.requireNonNull(capabilityId, "capabilityId");
    Objects.requireNonNull(classification, "classification");
    Objects.requireNonNull(sourceBars, "sourceBars");
    sourceBars = List.copyOf(sourceBars);
    if (classification == EvidenceClassification.MATCH) {
      if (evidenceId == null || evidenceId.isBlank()) {
        throw new IllegalArgumentException("MATCH requires an evidence identifier");
      }
      if (availableAt == null) {
        throw new IllegalArgumentException("MATCH requires original availability");
      }
    }
  }
}
