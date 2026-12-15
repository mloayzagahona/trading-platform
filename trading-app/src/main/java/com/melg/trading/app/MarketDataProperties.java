package com.melg.trading.app;

import com.melg.trading.core.Timeframe;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The {@code trading.market-data} configuration surface. Binding is optional: when the prefix is
 * absent the P0 in-memory fixture path remains active. When present, every property is required and
 * validated during binding, so an invalid configuration fails startup before any market-data source
 * can open.
 */
@ConfigurationProperties(MarketDataProperties.PREFIX)
record MarketDataProperties(
    String start,
    String end,
    String csvPath,
    String instrumentMetadataPath,
    String calendarPath,
    String contractId,
    List<String> timeframes,
    String calendarRevision,
    String resultsDirectory) {
  static final String PREFIX = "trading.market-data";

  MarketDataProperties {
    Instant startInstant = requireMinuteAlignedOffset(start, "start");
    Instant endInstant = requireMinuteAlignedOffset(end, "end");
    if (!startInstant.isBefore(endInstant)) {
      throw new IllegalArgumentException(
          "market-data start must precede end: start=" + start + ", end=" + end);
    }
    requireNonBlank(csvPath, "csvPath");
    requireNonBlank(instrumentMetadataPath, "instrumentMetadataPath");
    requireNonBlank(calendarPath, "calendarPath");
    requireNonBlank(contractId, "contractId");
    requireNonBlank(calendarRevision, "calendarRevision");
    requireNonBlank(resultsDirectory, "resultsDirectory");
    if (timeframes == null || timeframes.isEmpty()) {
      throw new IllegalArgumentException("market-data requires at least one timeframe");
    }
    timeframes.forEach(Timeframe::fromLabel);
  }

  /**
   * Returns a deterministic canonical rendering of the validated configuration. Its SHA-256 digest
   * is the manifest's configuration identity; equivalent configurations, such as the same instant
   * expressed with different UTC offsets, render identically.
   */
  String effectiveConfiguration() {
    return String.join(
        "\n",
        "calendarRevision=" + calendarRevision,
        "contractId=" + contractId,
        "csvPath=" + csvPath,
        "end=" + endInstant(),
        "instrumentMetadataPath=" + instrumentMetadataPath,
        "resultsDirectory=" + resultsDirectory,
        "start=" + startInstant(),
        "timeframes=" + String.join(",", timeframes));
  }

  /** Returns the parsed, validated run-range start as a UTC instant. */
  Instant startInstant() {
    return requireMinuteAlignedOffset(start, "start");
  }

  /** Returns the parsed, validated run-range end as a UTC instant. */
  Instant endInstant() {
    return requireMinuteAlignedOffset(end, "end");
  }

  private static Instant requireMinuteAlignedOffset(String value, String property) {
    requireNonBlank(value, property);
    OffsetDateTime parsed;
    try {
      // OffsetDateTime.parse rejects values without an explicit UTC offset.
      parsed = OffsetDateTime.parse(value);
    } catch (RuntimeException e) {
      throw new IllegalArgumentException(
          "market-data " + property + " must be an offset-bearing ISO-8601 instant: " + value);
    }
    Instant instant = parsed.toInstant();
    if (instant.getEpochSecond() % 60 != 0) {
      throw new IllegalArgumentException(
          "market-data " + property + " must be minute-aligned UTC: " + value);
    }
    return instant;
  }

  private static void requireNonBlank(String value, String property) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("market-data requires " + property);
    }
  }
}
