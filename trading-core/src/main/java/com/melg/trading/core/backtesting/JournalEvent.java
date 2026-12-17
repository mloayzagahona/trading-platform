package com.melg.trading.core.backtesting;

import java.time.Instant;
import java.util.Objects;

/** One ordered logical journal event from the P4 replay loop. */
public record JournalEvent(
    long sequence,
    Instant watermark,
    int phase,
    String type,
    String profileId,
    String contractId,
    String intentId,
    String orderId,
    String detail) {
  public JournalEvent {
    if (sequence <= 0) {
      throw new IllegalArgumentException("sequence must be positive");
    }
    Objects.requireNonNull(watermark, "watermark");
    if (phase < 1 || phase > 8) {
      throw new IllegalArgumentException("phase must be between 1 and 8: " + phase);
    }
    Objects.requireNonNull(type, "type");
    if (type.isBlank()) {
      throw new IllegalArgumentException("event type must not be blank");
    }
  }
}
