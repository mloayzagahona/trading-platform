package com.melg.trading.core.strategy;

import java.time.Instant;
import java.util.Objects;

/** Neutral cancel or exit request; an acknowledgement is still required before flatness. */
public record ProtectiveRequest(
    String requestId,
    String profileId,
    String contractId,
    ProtectiveAction action,
    String targetIntentId,
    Instant availableAt,
    String reason) {
  public ProtectiveRequest {
    requireNonblank(requestId, "requestId");
    requireNonblank(profileId, "profileId");
    requireNonblank(contractId, "contractId");
    requireNonblank(targetIntentId, "targetIntentId");
    requireNonblank(reason, "reason");
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(availableAt, "availableAt");
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
