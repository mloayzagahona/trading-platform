package com.melg.trading.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The sole publication event: every bar closing at one watermark, delivered as one immutable unit.
 * The watermark is the common close; {@code publishedAt} is the logical replay time of delivery.
 */
public record MarketSnapshot(Instant watermark, List<BarClosed> entries, Instant publishedAt) {
  public MarketSnapshot(Instant watermark, List<BarClosed> entries) {
    this(watermark, entries, readyAtOrAfter(watermark, entries));
  }

  public MarketSnapshot {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(entries, "entries");
    Objects.requireNonNull(publishedAt, "publishedAt");
    entries = List.copyOf(entries);
    if (entries.isEmpty()) {
      throw new IllegalArgumentException("A market snapshot must contain at least one closed bar");
    }
    for (BarClosed entry : entries) {
      if (!entry.closedAt().equals(watermark)) {
        throw new IllegalArgumentException("All snapshot entries must close at the same watermark");
      }
      if (entry.bar().availableAt().isAfter(publishedAt)) {
        throw new IllegalArgumentException(
            "A snapshot cannot be published before all bars are available");
      }
    }
  }

  /** Creates a snapshot when all entries are ready, without moving replay time backwards. */
  public static MarketSnapshot forReplay(Instant replayTime, List<BarClosed> entries) {
    Instant watermark =
        entries.stream()
            .map(BarClosed::closedAt)
            .max(Instant::compareTo)
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "A market snapshot must contain at least one closed bar"));
    return new MarketSnapshot(watermark, entries, readyAtOrAfter(replayTime, entries));
  }

  private static Instant readyAtOrAfter(Instant earliest, List<BarClosed> entries) {
    Instant readyAt = earliest;
    for (BarClosed entry : entries) {
      if (entry.bar().availableAt().isAfter(readyAt)) {
        readyAt = entry.bar().availableAt();
      }
    }
    return readyAt;
  }
}
