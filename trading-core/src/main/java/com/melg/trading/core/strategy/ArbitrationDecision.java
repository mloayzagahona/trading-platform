package com.melg.trading.core.strategy;

import java.util.Objects;

/** Arbitration outcome for one candidate, carrying the reason. */
public record ArbitrationDecision(
    String intentId, String profileId, ArbitrationStatus status, String reason) {
  public ArbitrationDecision {
    Objects.requireNonNull(intentId, "intentId");
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(reason, "reason");
    if (intentId.isBlank() || profileId.isBlank() || reason.isBlank()) {
      throw new IllegalArgumentException("arbitration decision fields must not be blank");
    }
  }
}
