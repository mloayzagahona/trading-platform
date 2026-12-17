package com.melg.trading.core.backtesting;

import java.util.Objects;

/** Input file SHA-256 identities and calendar revision copied into a P4 run manifest. */
public record InputIdentities(
    String csvSha256,
    String instrumentMetadataSha256,
    String calendarSha256,
    String calendarVersion) {
  public InputIdentities {
    requireSha256(csvSha256, "csvSha256");
    requireSha256(instrumentMetadataSha256, "instrumentMetadataSha256");
    requireSha256(calendarSha256, "calendarSha256");
    Objects.requireNonNull(calendarVersion, "calendarVersion");
    if (calendarVersion.isBlank()) {
      throw new IllegalArgumentException("calendarVersion must not be blank");
    }
  }

  private static void requireSha256(String value, String name) {
    Objects.requireNonNull(value, name);
    if (!value.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hex digest");
    }
  }
}
