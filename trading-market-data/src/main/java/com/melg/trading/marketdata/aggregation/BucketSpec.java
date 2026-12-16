package com.melg.trading.marketdata.aggregation;

import com.melg.trading.core.Timeframe;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One calendar-derived aggregation bucket. {@code lastMinute} is the final scheduled trading minute
 * of the bucket; its bar closes at {@code lastMinute} plus one minute. {@code truncated} marks a
 * bucket cut short by a scheduled break; truncated bars are excluded from pattern inputs.
 */
record BucketSpec(
    LocalDate tradingDay,
    Timeframe timeframe,
    Instant firstMinute,
    Instant lastMinute,
    int expectedCount,
    boolean truncated) {
  BucketSpec {
    Objects.requireNonNull(firstMinute, "firstMinute");
    Objects.requireNonNull(lastMinute, "lastMinute");
    if (firstMinute.isAfter(lastMinute)) {
      throw new IllegalArgumentException(
          "Bucket first minute must not follow last minute: " + firstMinute + ", " + lastMinute);
    }
    if (expectedCount <= 0) {
      throw new IllegalArgumentException("Bucket expectedCount must be positive: " + expectedCount);
    }
  }

  /** Returns the instant this bucket's bar closes at. */
  Instant closeAt() {
    return lastMinute.plusSeconds(60);
  }

  boolean contains(Instant minute) {
    return !minute.isBefore(firstMinute) && !minute.isAfter(lastMinute);
  }
}
