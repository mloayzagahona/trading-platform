package com.melg.trading.core.analysis;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Immutable result of evaluating one capability at a snapshot watermark. */
public record AnalysisResult(
    CapabilityId capabilityId,
    Instant watermark,
    Readiness readiness,
    BigDecimal value,
    Instant availableAt) {
  public AnalysisResult {
    Objects.requireNonNull(capabilityId, "capabilityId");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(readiness, "readiness");
    Objects.requireNonNull(availableAt, "availableAt");
    if ((readiness == Readiness.READY) != (value != null)) {
      throw new IllegalArgumentException("a value is required exactly when READY");
    }
  }

  public static AnalysisResult notReady(CapabilityId id, Instant watermark, Instant availableAt) {
    return new AnalysisResult(id, watermark, Readiness.NOT_READY, null, availableAt);
  }

  public static AnalysisResult ready(
      CapabilityId id, Instant watermark, BigDecimal value, Instant availableAt) {
    return new AnalysisResult(id, watermark, Readiness.READY, value, availableAt);
  }
}
