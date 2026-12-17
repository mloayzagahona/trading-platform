package com.melg.trading.core.analysis;

import com.melg.trading.core.CandleBar;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Additive typed match evidence produced by a causal analysis detector. The numeric P2 {@link
 * AnalysisResult} contract is preserved separately; this record retains source bars, original
 * availability, stable identity, parent/generation, and validity.
 */
public record EvidenceResult(
    CapabilityId capabilityId,
    Instant watermark,
    Instant availableAt,
    String evidenceId,
    String kind,
    String direction,
    List<CandleBar> sourceBars,
    String parentId,
    String generationId,
    Instant validUntil,
    Map<String, String> attributes) {
  public EvidenceResult {
    Objects.requireNonNull(capabilityId, "capabilityId");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(availableAt, "availableAt");
    Objects.requireNonNull(evidenceId, "evidenceId");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(sourceBars, "sourceBars");
    Objects.requireNonNull(attributes, "attributes");
    requireNonblank(evidenceId, "evidenceId");
    requireNonblank(kind, "kind");
    sourceBars = List.copyOf(sourceBars);
    attributes = Map.copyOf(attributes);
  }

  private static void requireNonblank(String value, String name) {
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
