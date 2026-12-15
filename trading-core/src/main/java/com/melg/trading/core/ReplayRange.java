package com.melg.trading.core;

import java.time.Instant;
import java.util.Objects;

/**
 * Explicit minute-aligned UTC bounds for a replay run. Replay covers bars closing after {@code
 * start} and at or before {@code end}.
 */
public record ReplayRange(Instant start, Instant end) {
  public ReplayRange {
    Objects.requireNonNull(start, "start");
    Objects.requireNonNull(end, "end");
    if (!isMinuteAligned(start) || !isMinuteAligned(end)) {
      throw new IllegalArgumentException(
          "Replay range bounds must be minute-aligned UTC instants: start="
              + start
              + ", end="
              + end);
    }
    if (!start.isBefore(end)) {
      throw new IllegalArgumentException(
          "Replay range start must precede end: start=" + start + ", end=" + end);
    }
  }

  private static boolean isMinuteAligned(Instant instant) {
    return instant.getEpochSecond() % 60 == 0;
  }
}
