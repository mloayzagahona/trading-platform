package com.melg.trading.core.backtesting;

import java.util.Objects;

/** Structural minimum counts of completed history for a versioned strategy profile. */
public record WarmupRequirement(
    String profileId,
    String profileVersion,
    int dailyBiasPoiBars,
    int m15ContextBars,
    int h4WickAlignmentBars,
    int h4ObjectiveBars,
    int h1InvalidationBars) {
  public WarmupRequirement {
    requireNonblank(profileId, "profileId");
    requireNonblank(profileVersion, "profileVersion");
    requirePositive(dailyBiasPoiBars, "dailyBiasPoiBars");
    requirePositive(m15ContextBars, "m15ContextBars");
    requirePositive(h4WickAlignmentBars, "h4WickAlignmentBars");
    requirePositive(h4ObjectiveBars, "h4ObjectiveBars");
    requirePositive(h1InvalidationBars, "h1InvalidationBars");
  }

  private static void requireNonblank(String value, String name) {
    if (Objects.requireNonNull(value, name).isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }

  private static void requirePositive(int value, String name) {
    if (value <= 0) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }
}
