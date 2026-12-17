package com.melg.trading.core.backtesting;

import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** One all-or-nothing simulated fill with costs and logical interval metadata. */
public record Fill(
    String fillId,
    String orderId,
    String intentId,
    String riskDecisionId,
    String profileId,
    String contractId,
    Direction direction,
    OrderRole role,
    int quantity,
    BigDecimal fillPrice,
    BigDecimal modeledPrice,
    BigDecimal slippageAmount,
    BigDecimal fee,
    BigDecimal spreadCost,
    Instant watermark,
    Instant intervalStart,
    Instant intervalEnd,
    String reason) {
  public Fill {
    requireNonblank(fillId, "fillId");
    requireNonblank(orderId, "orderId");
    requireNonblank(intentId, "intentId");
    requireNonblank(riskDecisionId, "riskDecisionId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(direction, "direction");
    Objects.requireNonNull(role, "role");
    if (quantity <= 0) {
      throw new IllegalArgumentException("fill quantity must be positive");
    }
    requirePositive(fillPrice, "fillPrice");
    requirePositive(modeledPrice, "modeledPrice");
    requireNonnegative(slippageAmount, "slippageAmount");
    requireNonnegative(fee, "fee");
    requireNonnegative(spreadCost, "spreadCost");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(intervalStart, "intervalStart");
    Objects.requireNonNull(intervalEnd, "intervalEnd");
    requireNonblank(reason, "reason");
  }

  private static void requirePositive(BigDecimal value, String name) {
    Objects.requireNonNull(value, name);
    if (value.signum() <= 0) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }

  private static void requireNonnegative(BigDecimal value, String name) {
    Objects.requireNonNull(value, name);
    if (value.signum() < 0) {
      throw new IllegalArgumentException(name + " must not be negative");
    }
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
