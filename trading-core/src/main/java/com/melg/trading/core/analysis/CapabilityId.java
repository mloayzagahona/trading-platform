package com.melg.trading.core.analysis;

import java.util.Objects;

/** Identifies an analysis capability. */
public record CapabilityId(String value) {
  public CapabilityId {
    Objects.requireNonNull(value, "value");
    if (value.isBlank()) {
      throw new IllegalArgumentException("capability ID must not be blank");
    }
  }
}
