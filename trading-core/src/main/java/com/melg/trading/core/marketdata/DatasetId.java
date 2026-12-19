package com.melg.trading.core.marketdata;

import java.util.Objects;

/** Caller-supplied, immutable dataset identity. */
public record DatasetId(String value) {
  public DatasetId {
    Objects.requireNonNull(value, "value");
    if (value.isBlank()) {
      throw new IllegalArgumentException("DatasetId value must not be blank");
    }
  }
}
