package com.melg.trading.core;

import java.time.Instant;
import java.util.Objects;

public record BarClosed(CandleBar bar) {
  public BarClosed {
    Objects.requireNonNull(bar, "bar");
  }

  public Instant closedAt() {
    return bar.end();
  }
}
