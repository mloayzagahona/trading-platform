package com.melg.trading.core.backtesting;

import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** One closed simulated trade with its frozen risk and cost attribution. */
public record TradeRecord(
    String tradeId,
    String intentId,
    String riskDecisionId,
    String profileId,
    String contractId,
    Direction direction,
    int quantity,
    String entryFillId,
    String exitFillId,
    Instant entryWatermark,
    Instant exitWatermark,
    BigDecimal entryPrice,
    BigDecimal exitPrice,
    BigDecimal plannedRisk,
    BigDecimal grossPnl,
    BigDecimal fees,
    BigDecimal spreadCost,
    BigDecimal slippageCost,
    BigDecimal netPnl,
    String exitReason,
    String ambiguityMarker) {
  public TradeRecord {
    requireNonblank(tradeId, "tradeId");
    requireNonblank(intentId, "intentId");
    requireNonblank(riskDecisionId, "riskDecisionId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(direction, "direction");
    if (quantity <= 0) {
      throw new IllegalArgumentException("trade quantity must be positive");
    }
    requireNonblank(entryFillId, "entryFillId");
    requireNonblank(exitFillId, "exitFillId");
    Objects.requireNonNull(entryWatermark, "entryWatermark");
    Objects.requireNonNull(exitWatermark, "exitWatermark");
    requirePositive(entryPrice, "entryPrice");
    requirePositive(exitPrice, "exitPrice");
    requirePositive(plannedRisk, "plannedRisk");
    Objects.requireNonNull(grossPnl, "grossPnl");
    requireNonnegative(fees, "fees");
    requireNonnegative(spreadCost, "spreadCost");
    requireNonnegative(slippageCost, "slippageCost");
    Objects.requireNonNull(netPnl, "netPnl");
    requireNonblank(exitReason, "exitReason");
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
