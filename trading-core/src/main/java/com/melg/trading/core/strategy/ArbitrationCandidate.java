package com.melg.trading.core.strategy;

import java.util.Objects;

/** One eligible entry intention offered to same-watermark arbitration. */
public record ArbitrationCandidate(String profileId, int priority, TradeIntent intent) {
  public ArbitrationCandidate {
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(intent, "intent");
    if (profileId.isBlank()) {
      throw new IllegalArgumentException("profileId must not be blank");
    }
    if (priority < 0) {
      throw new IllegalArgumentException("priority must not be negative: " + priority);
    }
  }
}
