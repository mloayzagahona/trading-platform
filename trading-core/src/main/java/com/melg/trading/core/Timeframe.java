package com.melg.trading.core;

import java.util.Objects;

/** Candle bar timeframe identified by its conventional label. */
public enum Timeframe {
  MINUTE_1("1m"),
  MINUTE_5("5m"),
  MINUTE_15("15m"),
  HOUR_1("1h"),
  HOUR_4("4h"),
  DAY_1("1d");

  private final String label;

  Timeframe(String label) {
    this.label = label;
  }

  /** Returns the conventional label used in configuration and output. */
  public String label() {
    return label;
  }

  /** Resolves a timeframe from its label, rejecting anything unsupported. */
  public static Timeframe fromLabel(String label) {
    Objects.requireNonNull(label, "label");
    for (Timeframe timeframe : values()) {
      if (timeframe.label.equals(label)) {
        return timeframe;
      }
    }
    throw new IllegalArgumentException("Unsupported timeframe: " + label);
  }
}
