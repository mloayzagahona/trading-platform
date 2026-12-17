package com.melg.trading.core.strategy;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Same-watermark arbitration input; exposure is read-only. */
public record ArbitrationRequest(
    Instant watermark, List<ArbitrationCandidate> candidates, Set<String> exposedContracts) {
  public ArbitrationRequest {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(candidates, "candidates");
    Objects.requireNonNull(exposedContracts, "exposedContracts");
    candidates = List.copyOf(candidates);
    exposedContracts = Set.copyOf(exposedContracts);
  }
}
