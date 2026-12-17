package com.melg.trading.core.strategy;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Observable strategy decision or transition with reason and evidence lineage. */
public record StrategyDecision(
    String decisionId,
    Instant watermark,
    String profileId,
    StrategyState previousState,
    StrategyState nextState,
    String outcome,
    String reason,
    List<String> evidenceIds,
    String generationId) {
  public StrategyDecision {
    requireNonblank(decisionId, "decisionId");
    requireNonblank(profileId, "profileId");
    requireNonblank(outcome, "outcome");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(previousState, "previousState");
    Objects.requireNonNull(nextState, "nextState");
    Objects.requireNonNull(evidenceIds, "evidenceIds");
    evidenceIds = List.copyOf(evidenceIds);
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
