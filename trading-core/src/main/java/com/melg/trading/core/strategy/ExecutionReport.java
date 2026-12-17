package com.melg.trading.core.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Execution feedback supplied to the strategy; P3 fixtures script these rather than simulate. */
public record ExecutionReport(
    String reportId,
    String intentId,
    String contractId,
    ExecutionReportType type,
    BigDecimal price,
    int quantity,
    String reason,
    Instant reportedAt) {
  public ExecutionReport {
    requireNonblank(reportId, "reportId");
    requireNonblank(intentId, "intentId");
    requireNonblank(contractId, "contractId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(reportedAt, "reportedAt");
    if (quantity < 0) {
      throw new IllegalArgumentException("quantity must not be negative: " + quantity);
    }
    if (type == ExecutionReportType.FULL_FILL) {
      if (price == null || price.signum() <= 0) {
        throw new IllegalArgumentException("FULL_FILL requires a positive price");
      }
      if (quantity <= 0) {
        throw new IllegalArgumentException("FULL_FILL requires a positive quantity");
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
