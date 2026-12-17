package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.util.Objects;

/** Validated contract facts required by risk validation, simulation, and reporting. */
public record InstrumentFacts(
    String contractId,
    String root,
    String exchange,
    BigDecimal tickSize,
    BigDecimal pointValue,
    String currency) {
  public InstrumentFacts {
    requireNonblank(contractId, "contractId");
    requireNonblank(root, "root");
    requireNonblank(exchange, "exchange");
    requireNonblank(currency, "currency");
    requirePositive(tickSize, "tickSize");
    requirePositive(pointValue, "pointValue");
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }

  private static void requirePositive(BigDecimal value, String name) {
    Objects.requireNonNull(value, name);
    if (value.signum() <= 0) {
      throw new IllegalArgumentException(name + " must be positive: " + value);
    }
  }
}
