package com.melg.trading.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A closed candle bar. Base bars carry {@link Timeframe#MINUTE_1}; aggregates carry the timeframe
 * they aggregate. {@code truncated} marks an intraday bucket cut short by a scheduled break; such
 * bars are excluded from pattern inputs.
 */
public record CandleBar(
    String contractId,
    Timeframe timeframe,
    Instant start,
    Instant end,
    Instant availableAt,
    long sourceSequence,
    BigDecimal open,
    BigDecimal high,
    BigDecimal low,
    BigDecimal close,
    long volume,
    boolean truncated) {
  public CandleBar {
    Objects.requireNonNull(contractId, "contractId");
    Objects.requireNonNull(timeframe, "timeframe");
    Objects.requireNonNull(start, "start");
    Objects.requireNonNull(end, "end");
    Objects.requireNonNull(availableAt, "availableAt");
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(high, "high");
    Objects.requireNonNull(low, "low");
    Objects.requireNonNull(close, "close");
    if (sourceSequence < 0) {
      throw new IllegalArgumentException("sourceSequence must not be negative: " + sourceSequence);
    }
    if (!start.isBefore(end) || availableAt.isBefore(end)) {
      throw new IllegalArgumentException(
          "A closed bar must end after it starts and be available at or after its end");
    }
  }
}
