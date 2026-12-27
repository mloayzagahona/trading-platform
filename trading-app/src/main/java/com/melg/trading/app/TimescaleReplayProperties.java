package com.melg.trading.app;

import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The {@code trading.replay} configuration surface for pinned TimescaleDB replay. When present,
 * every property is required and validated during binding, so an invalid configuration fails
 * startup before any database connection or market-data source opens.
 */
@ConfigurationProperties(TimescaleReplayProperties.PREFIX)
record TimescaleReplayProperties(
    String datasetId,
    String profileId,
    String contractId,
    String start,
    String end,
    List<String> timeframes,
    String resultsDirectory,
    String instrumentMetadataPath,
    String calendarPath,
    String calendarRevision,
    String source,
    String account) {
  static final String PREFIX = "trading.replay";

  static final List<String> KNOWN_KEYS =
      List.of(
          "dataset-id",
          "profile-id",
          "contract-id",
          "start",
          "end",
          "timeframes",
          "results-directory",
          "instrument-metadata-path",
          "calendar-path",
          "calendar-revision",
          "source",
          "account");

  private static final Pattern CANONICAL_UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  TimescaleReplayProperties {
    if (datasetId == null || !CANONICAL_UUID.matcher(datasetId).matches()) {
      throw MarketDataInputException.forProperty(
          "trading.replay.dataset-id", "replay requires a canonical UUID dataset id");
    }
    requireNonBlank(profileId, "profileId");
    requireNonBlank(contractId, "contractId");
    requireNonBlank(resultsDirectory, "resultsDirectory");
    requireNonBlank(instrumentMetadataPath, "instrumentMetadataPath");
    requireNonBlank(calendarPath, "calendarPath");
    requireNonBlank(calendarRevision, "calendarRevision");
    requireNonBlank(source, "source");
    requireNonBlank(account, "account");
    Instant startInstant = requireMinuteAlignedOffset(start, "start");
    Instant endInstant = requireMinuteAlignedOffset(end, "end");
    if (!startInstant.isBefore(endInstant)) {
      throw MarketDataInputException.forProperty("trading.replay.start", "must precede end=" + end);
    }
    if (timeframes == null || timeframes.isEmpty()) {
      throw MarketDataInputException.forProperty(
          "trading.replay.timeframes", "replay requires at least one timeframe");
    }
    for (String timeframe : timeframes) {
      try {
        Timeframe.fromLabel(timeframe);
      } catch (RuntimeException e) {
        throw MarketDataInputException.forProperty(
            "trading.replay.timeframes", "Unsupported timeframe: " + timeframe);
      }
    }
  }

  UUID datasetUuid() {
    return UUID.fromString(datasetId);
  }

  Instant startInstant() {
    return requireMinuteAlignedOffset(start, "start");
  }

  Instant endInstant() {
    return requireMinuteAlignedOffset(end, "end");
  }

  List<Timeframe> timeframeValues() {
    return timeframes.stream().map(Timeframe::fromLabel).toList();
  }

  Path resultsPath() {
    return Path.of(resultsDirectory);
  }

  Path instrumentMetadataFile() {
    return Path.of(instrumentMetadataPath);
  }

  Path calendarFile() {
    return Path.of(calendarPath);
  }

  /** Path-free canonical rendering of semantic replay configuration for run hashing. */
  String semanticConfiguration() {
    return String.join(
        "\n",
        "profileId=" + profileId,
        "datasetId=" + datasetId,
        "contractId=" + contractId,
        "source=" + source,
        "account=" + account,
        "start=" + startInstant(),
        "end=" + endInstant(),
        "timeframes=" + String.join(",", timeframes),
        "calendarRevision=" + calendarRevision);
  }

  private static Instant requireMinuteAlignedOffset(String value, String property) {
    requireNonBlank(value, property);
    OffsetDateTime parsed;
    try {
      // OffsetDateTime.parse rejects values without an explicit UTC offset.
      parsed = OffsetDateTime.parse(value);
    } catch (RuntimeException e) {
      throw MarketDataInputException.forProperty(
          "trading.replay." + property, "must be an offset-bearing ISO-8601 instant: " + value);
    }
    Instant instant = parsed.toInstant();
    if (instant.getEpochSecond() % 60 != 0 || instant.getNano() != 0) {
      throw MarketDataInputException.forProperty(
          "trading.replay." + property, "must be minute-aligned UTC: " + value);
    }
    return instant;
  }

  private static void requireNonBlank(String value, String property) {
    if (value == null || value.isBlank()) {
      throw MarketDataInputException.forProperty(
          "trading.replay." + kebabCase(property), "replay requires " + property);
    }
  }

  private static String kebabCase(String value) {
    return value.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
  }
}
