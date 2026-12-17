package com.melg.trading.core.backtesting;

import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Marked open exposure retained at end of data or reported separately from closed trades. */
public record OpenPosition(
    String intentId,
    String riskDecisionId,
    String profileId,
    String contractId,
    Direction direction,
    int quantity,
    Instant entryWatermark,
    BigDecimal entryPrice,
    BigDecimal plannedRisk,
    BigDecimal stopPrice,
    BigDecimal targetPrice,
    Instant markWatermark,
    BigDecimal markPrice,
    BigDecimal unrealizedGrossPnl,
    BigDecimal entryCostsPaid,
    String entryOrderId,
    String entryFillId,
    List<String> evidenceIds) {
  public OpenPosition {
    requireNonblank(intentId, "intentId");
    requireNonblank(riskDecisionId, "riskDecisionId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(direction, "direction");
    if (quantity <= 0) {
      throw new IllegalArgumentException("open position quantity must be positive");
    }
    Objects.requireNonNull(entryWatermark, "entryWatermark");
    Objects.requireNonNull(entryPrice, "entryPrice");
    Objects.requireNonNull(plannedRisk, "plannedRisk");
    Objects.requireNonNull(stopPrice, "stopPrice");
    Objects.requireNonNull(targetPrice, "targetPrice");
    Objects.requireNonNull(markWatermark, "markWatermark");
    Objects.requireNonNull(markPrice, "markPrice");
    Objects.requireNonNull(unrealizedGrossPnl, "unrealizedGrossPnl");
    Objects.requireNonNull(entryCostsPaid, "entryCostsPaid");
    requireNonblank(entryOrderId, "entryOrderId");
    requireNonblank(entryFillId, "entryFillId");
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
