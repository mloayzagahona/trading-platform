package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.Objects;

/** Exact scope of a requested market-data operation. */
public record AccessScope(
    Operation operation,
    String inputReference,
    String source,
    String account,
    String datasetId,
    PlannedRange plannedRange) {
  public enum Operation {
    ACQUIRE,
    STORE,
    REPLAY
  }

  /** Half-open coverage interval expressed in UTC instants. */
  public record PlannedRange(Instant startInclusive, Instant endExclusive) {
    public PlannedRange {
      Objects.requireNonNull(startInclusive, "startInclusive");
      Objects.requireNonNull(endExclusive, "endExclusive");
      if (!startInclusive.isBefore(endExclusive)) {
        throw new IllegalArgumentException("planned range must have positive duration");
      }
    }
  }
}
