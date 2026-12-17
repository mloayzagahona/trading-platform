package com.melg.trading.core.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Neutral entry intention; not an order or a fill. */
public record TradeIntent(
    String intentId,
    String profileId,
    String contractId,
    Direction direction,
    String entryPolicy,
    BigDecimal entryPrice,
    BigDecimal stopPrice,
    BigDecimal targetPrice,
    int quantity,
    Instant availableAt,
    Instant expiresAt,
    String setupId,
    List<String> evidenceIds) {
  public TradeIntent {
    requireNonblank(intentId, "intentId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    requireNonblank(entryPolicy, "entryPolicy");
    requireNonblank(setupId, "setupId");
    Objects.requireNonNull(direction, "direction");
    Objects.requireNonNull(entryPrice, "entryPrice");
    Objects.requireNonNull(stopPrice, "stopPrice");
    Objects.requireNonNull(targetPrice, "targetPrice");
    Objects.requireNonNull(availableAt, "availableAt");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Objects.requireNonNull(evidenceIds, "evidenceIds");
    if (quantity <= 0) {
      throw new IllegalArgumentException("quantity must be positive: " + quantity);
    }
    if (entryPrice.signum() <= 0 || stopPrice.signum() <= 0 || targetPrice.signum() <= 0) {
      throw new IllegalArgumentException("prices must be positive");
    }
    if (!availableAt.isBefore(expiresAt)) {
      throw new IllegalArgumentException("availableAt must be before exclusive expiresAt");
    }
    if (direction == Direction.LONG
        && !(stopPrice.compareTo(entryPrice) < 0 && entryPrice.compareTo(targetPrice) < 0)) {
      throw new IllegalArgumentException("long intent requires stop < entry < target");
    }
    if (direction == Direction.SHORT
        && !(targetPrice.compareTo(entryPrice) < 0 && entryPrice.compareTo(stopPrice) < 0)) {
      throw new IllegalArgumentException("short intent requires target < entry < stop");
    }
    evidenceIds = List.copyOf(evidenceIds);
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
