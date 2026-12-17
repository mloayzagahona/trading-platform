package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Observable risk validation result for one intention. */
public record RiskDecision(
    String decisionId,
    String intentId,
    String profileId,
    String contractId,
    Instant watermark,
    RiskStatus status,
    String reason,
    int approvedQuantity,
    BigDecimal plannedRisk) {
  public enum RiskStatus {
    ACCEPTED,
    REJECTED
  }

  public RiskDecision {
    requireNonblank(decisionId, "decisionId");
    requireNonblank(intentId, "intentId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(status, "status");
    requireNonblank(reason, "reason");
    if (approvedQuantity < 0) {
      throw new IllegalArgumentException("approvedQuantity must not be negative");
    }
    Objects.requireNonNull(plannedRisk, "plannedRisk");
    if (plannedRisk.signum() < 0) {
      throw new IllegalArgumentException("plannedRisk must not be negative");
    }
    if (status == RiskStatus.ACCEPTED) {
      if (approvedQuantity <= 0) {
        throw new IllegalArgumentException("accepted risk decision requires positive quantity");
      }
      if (plannedRisk.signum() <= 0) {
        throw new IllegalArgumentException("accepted risk decision requires positive planned risk");
      }
    }
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
