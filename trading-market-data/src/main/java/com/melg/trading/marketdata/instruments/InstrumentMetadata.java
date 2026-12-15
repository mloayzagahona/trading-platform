package com.melg.trading.marketdata.instruments;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Versioned reference facts for one contract. {@code pointValue} or {@code multiplier} carries the
 * contract's point value; {@code expiry} and {@code rollover} are present where applicable.
 */
public record InstrumentMetadata(
    String contractId,
    String root,
    String exchange,
    BigDecimal tickSize,
    BigDecimal pointValue,
    BigDecimal multiplier,
    String currency,
    LocalDate expiry,
    String rollover) {
  public InstrumentMetadata {
    requireNonBlank(contractId, "contractId");
    requireNonBlank(root, "root");
    requireNonBlank(exchange, "exchange");
    requireNonBlank(currency, "currency");
    requirePositive(tickSize, "tickSize");
    if (pointValue == null && multiplier == null) {
      throw new IllegalArgumentException(
          "Instrument " + contractId + " must declare pointValue or multiplier");
    }
    if (pointValue != null) {
      requirePositive(pointValue, "pointValue");
    }
    if (multiplier != null) {
      requirePositive(multiplier, "multiplier");
    }
  }

  private static void requireNonBlank(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Instrument metadata requires " + field);
    }
  }

  private static void requirePositive(BigDecimal value, String field) {
    if (value == null || value.signum() <= 0) {
      throw new IllegalArgumentException(field + " must be positive: " + value);
    }
  }
}
