package com.melg.trading.core.backtesting;

import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable report view of one simulated order, including attached protective orders. */
public record SimulatedOrder(
    String orderId,
    String intentId,
    String riskDecisionId,
    String profileId,
    String contractId,
    Direction direction,
    OrderRole role,
    OrderType type,
    int quantity,
    BigDecimal price,
    Instant submittedAt,
    Instant availableAt,
    Instant expiresAt,
    Instant activeFrom,
    OrderStatus status,
    Instant terminalAt,
    String terminalReason,
    List<String> evidenceIds,
    BigDecimal plannedRisk) {
  public SimulatedOrder {
    requireNonblank(orderId, "orderId");
    requireNonblank(intentId, "intentId");
    requireNonblank(riskDecisionId, "riskDecisionId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(direction, "direction");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(type, "type");
    if (quantity <= 0) {
      throw new IllegalArgumentException("order quantity must be positive");
    }
    if (type != OrderType.MARKET && (price == null || price.signum() <= 0)) {
      throw new IllegalArgumentException(type + " order requires a positive price");
    }
    Objects.requireNonNull(submittedAt, "submittedAt");
    Objects.requireNonNull(availableAt, "availableAt");
    Objects.requireNonNull(status, "status");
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
