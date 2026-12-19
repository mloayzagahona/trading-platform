package com.melg.trading.core.marketdata;

import java.util.Objects;

/**
 * Outcome of a staging or reconciliation attempt. {@code staged} is non-null if and only if {@code
 * status} is {@link Status#STAGED}. {@code category} and {@code reason} carry a safe category and
 * reason for {@link Status#REJECTED} and {@link Status#UNAVAILABLE}; they never contain
 * credentials, row values, raw URLs, or unsanitized driver/filesystem causes.
 */
public record StagingResult(Status status, StagedDataset staged, String category, String reason) {
  public enum Status {
    /** A verified stage exists or was committed. */
    STAGED,
    /** Nothing is committed; retry is safe. */
    RETRYABLE,
    /** Proven persisted mismatch; ID is terminal. */
    QUARANTINED,
    /** A safe rejection (input, entitlement, conflict, quarantined ID, or readiness). */
    REJECTED,
    /** Transient read/availability failure; no state change was made. */
    UNAVAILABLE
  }

  public StagingResult {
    Objects.requireNonNull(status, "status");
    if (status == Status.STAGED) {
      Objects.requireNonNull(staged, "staged must be present when STAGED");
    } else {
      staged = null;
    }
    if (reason != null && reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    if (status != Status.STAGED && status != Status.RETRYABLE) {
      if (category == null || category.isBlank()) {
        throw new IllegalArgumentException("category must be present for " + status);
      }
    }
  }

  public static StagingResult staged(StagedDataset staged) {
    return new StagingResult(Status.STAGED, staged, null, null);
  }

  public static StagingResult retryable(String reason) {
    return new StagingResult(Status.RETRYABLE, null, null, reason);
  }

  public static StagingResult rejected(String category, String reason) {
    return new StagingResult(Status.REJECTED, null, category, reason);
  }

  public static StagingResult quarantined(String category, String reason) {
    return new StagingResult(Status.QUARANTINED, null, category, reason);
  }

  public static StagingResult unavailable(String category, String reason) {
    return new StagingResult(Status.UNAVAILABLE, null, category, reason);
  }
}
