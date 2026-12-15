package com.melg.trading.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The sole publication event: every bar closing at one watermark, delivered as one immutable unit
 * no earlier than the latest included bar availability.
 */
public record MarketSnapshot(Instant watermark, List<BarClosed> entries) {
  public MarketSnapshot {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(entries, "entries");
    entries = List.copyOf(entries);
    if (entries.isEmpty()) {
      throw new IllegalArgumentException("A market snapshot must contain at least one closed bar");
    }
  }
}
