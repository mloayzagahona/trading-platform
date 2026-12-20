package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Lossless close group delivered to research inspection and parity traces. */
public record ResearchSnapshot(Instant watermark, Instant asOf, List<SnapshotBar> bars) {
  public ResearchSnapshot {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(asOf, "asOf");
    bars = List.copyOf(Objects.requireNonNull(bars, "bars"));
  }
}
