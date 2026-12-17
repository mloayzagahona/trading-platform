package com.melg.trading.core.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Explicit strategy-to-simulator target modification request after an actual fill. */
public record TargetModification(
    String modificationId,
    String profileId,
    String intentId,
    String contractId,
    BigDecimal targetPrice,
    Instant availableAt,
    String reason) {
  public TargetModification {
    requireNonblank(modificationId, "modificationId");
    requireNonblank(profileId, "profileId");
    requireNonblank(intentId, "intentId");
    requireNonblank(contractId, "contractId");
    requireNonblank(reason, "reason");
    Objects.requireNonNull(targetPrice, "targetPrice");
    Objects.requireNonNull(availableAt, "availableAt");
    if (targetPrice.signum() <= 0) {
      throw new IllegalArgumentException("targetPrice must be positive: " + targetPrice);
    }
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
