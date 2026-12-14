package com.melg.trading.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record CandleBar(
    String contractId,
    Instant start,
    Instant end,
    Instant availableAt,
    BigDecimal open,
    BigDecimal high,
    BigDecimal low,
    BigDecimal close,
    long volume) {
  public CandleBar {
    Objects.requireNonNull(contractId, "contractId");
    Objects.requireNonNull(start, "start");
    Objects.requireNonNull(end, "end");
    Objects.requireNonNull(availableAt, "availableAt");
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(high, "high");
    Objects.requireNonNull(low, "low");
    Objects.requireNonNull(close, "close");
    if (!start.isBefore(end) || availableAt.isBefore(end)) {
      throw new IllegalArgumentException(
          "A closed bar must end after it starts and be available at or after its end");
    }
  }
}
