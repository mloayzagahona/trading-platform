package com.melg.trading.core.strategy;

import java.util.List;
import java.util.Objects;

/** Deterministic arbitration result, ordered by contract-independent candidate key. */
public record ArbitrationResult(List<ArbitrationDecision> decisions) {
  public ArbitrationResult {
    Objects.requireNonNull(decisions, "decisions");
    decisions = List.copyOf(decisions);
  }

  public List<ArbitrationDecision> selected() {
    return decisions.stream()
        .filter(decision -> decision.status() == ArbitrationStatus.SELECTED)
        .toList();
  }
}
