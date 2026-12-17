package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Final report row for one pre-arbitration strategy intention. */
public record SignalRow(
    Instant watermark,
    String profileId,
    String contractId,
    String intentId,
    Direction direction,
    String entryPolicy,
    BigDecimal entryPrice,
    BigDecimal stopPrice,
    BigDecimal targetPrice,
    int quantity,
    Instant availableAt,
    Instant expiresAt,
    String setupId,
    List<String> evidenceIds,
    String arbitrationStatus,
    String riskDecisionId,
    String riskStatus,
    String rejectionReason,
    String orderId) {
  public SignalRow {
    evidenceIds = List.copyOf(evidenceIds);
  }
}
