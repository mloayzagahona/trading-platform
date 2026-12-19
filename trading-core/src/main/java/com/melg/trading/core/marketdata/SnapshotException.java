package com.melg.trading.core.marketdata;

import java.util.Objects;
import java.util.Set;

/** Safe typed failure for D4 mapping, parity, roll, publication, and read paths. */
public final class SnapshotException extends RuntimeException {
  private static final Set<String> CATEGORIES =
      Set.of(
          "MD_AGGREGATE_INVALID",
          "MD_PARITY_MISMATCH",
          "MD_ROLL_INVALID",
          "MD_ROLL_EVIDENCE_MISSING",
          "MD_SNAPSHOT_INVALID",
          "MD_SNAPSHOT_CORRUPT",
          "MD_PUBLICATION_CONFLICT",
          "MD_PROFILE_INVALID",
          "MD_SNAPSHOT_UNAVAILABLE",
          "MD_RANGE_INVALID",
          "DATA_ACCESS_DENIED",
          "DB_INCOMPATIBLE",
          "DB_TIMEZONE",
          "DB_SCHEMA",
          "DB_ROLE",
          "DB_UNREACHABLE");

  private final String category;

  public SnapshotException(String category, String reason) {
    super(
        Objects.requireNonNull(category, "category")
            + ": "
            + Objects.requireNonNull(reason, "reason"));
    if (!CATEGORIES.contains(category)) {
      throw new IllegalArgumentException("unknown snapshot failure category");
    }
    this.category = category;
  }

  public String category() {
    return category;
  }
}
