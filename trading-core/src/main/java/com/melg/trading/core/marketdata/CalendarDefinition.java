package com.melg.trading.core.marketdata;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Frozen, versioned dated product calendar/session definition. */
public record CalendarDefinition(
    String root, String version, String digest, ZoneId zone, List<Day> days) {
  public CalendarDefinition {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(digest, "digest");
    Objects.requireNonNull(zone, "zone");
    days = List.copyOf(Objects.requireNonNull(days, "days"));
  }

  /** One dated exchange trading day with explicit trading and closed UTC segments. */
  public record Day(
      LocalDate tradingDate,
      List<AccessScope.PlannedRange> tradingSegments,
      List<AccessScope.PlannedRange> closedSegments) {
    public Day {
      Objects.requireNonNull(tradingDate, "tradingDate");
      tradingSegments = List.copyOf(Objects.requireNonNull(tradingSegments, "tradingSegments"));
      closedSegments = List.copyOf(Objects.requireNonNull(closedSegments, "closedSegments"));
    }
  }

  public static String computeDigest(String root, String version, ZoneId zone, List<Day> days) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(zone, "zone");
    Objects.requireNonNull(days, "days");
    StringBuilder payload = new StringBuilder();
    payload.append("{\"days\":[");
    List<Day> orderedDays =
        days.stream()
            .sorted(
                Comparator.comparing(Day::tradingDate)
                    .thenComparing(day -> day.tradingSegments().toString())
                    .thenComparing(day -> day.closedSegments().toString()))
            .toList();
    for (int index = 0; index < orderedDays.size(); index++) {
      if (index > 0) {
        payload.append(',');
      }
      Day day = orderedDays.get(index);
      payload.append("{\"closedSegments\":");
      appendSegments(payload, day.closedSegments());
      payload.append(",\"tradingDate\":");
      appendString(payload, day.tradingDate().toString());
      payload.append(",\"tradingSegments\":");
      appendSegments(payload, day.tradingSegments());
      payload.append('}');
    }
    payload.append("],\"root\":");
    appendString(payload, root);
    payload.append(",\"version\":");
    appendString(payload, version);
    payload.append(",\"zone\":");
    appendString(payload, zone.getId());
    payload.append('}');
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(payload.toString().getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  public String computedDigest() {
    return computeDigest(root, version, zone, days);
  }

  private static void appendSegments(
      StringBuilder payload, List<AccessScope.PlannedRange> segments) {
    payload.append('[');
    List<AccessScope.PlannedRange> ordered =
        segments.stream()
            .sorted(
                Comparator.comparing(AccessScope.PlannedRange::startInclusive)
                    .thenComparing(AccessScope.PlannedRange::endExclusive))
            .toList();
    for (int index = 0; index < ordered.size(); index++) {
      if (index > 0) {
        payload.append(',');
      }
      AccessScope.PlannedRange segment = ordered.get(index);
      payload.append("{\"endExclusive\":");
      appendString(payload, formatInstant(segment.endExclusive()));
      payload.append(",\"startInclusive\":");
      appendString(payload, formatInstant(segment.startInclusive()));
      payload.append('}');
    }
    payload.append(']');
  }

  private static String formatInstant(Instant instant) {
    return instant.toString();
  }

  private static void appendString(StringBuilder payload, String value) {
    payload.append('"');
    for (int index = 0; index < value.length(); index++) {
      char character = value.charAt(index);
      switch (character) {
        case '"' -> payload.append("\\\"");
        case '\\' -> payload.append("\\\\");
        case '\b' -> payload.append("\\b");
        case '\f' -> payload.append("\\f");
        case '\n' -> payload.append("\\n");
        case '\r' -> payload.append("\\r");
        case '\t' -> payload.append("\\t");
        default -> {
          if (character < 0x20) {
            payload.append(String.format("\\u%04x", (int) character));
          } else {
            payload.append(character);
          }
        }
      }
    }
    payload.append('"');
  }
}
