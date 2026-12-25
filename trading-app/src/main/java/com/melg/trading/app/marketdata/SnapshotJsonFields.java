package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Strict JSON field validation and metadata sub-decoding helpers. */
final class SnapshotJsonFields {
  private SnapshotJsonFields() {}

  static List<BucketSummary> summaries(JsonNode array) {
    List<BucketSummary> definitions = new ArrayList<>();
    for (JsonNode node : array) {
      requireObject(node, "bucket summary");
      Key key =
          new Key(
              text(node, "contract_id"),
              MarketFrame.valueOf(text(node, "frame")),
              instant(node, "bucket_start"));
      // Pre-halt payloads predate the documented_halt_minutes key; absence means zero.
      long documentedHalt =
          node.get("documented_halt_minutes") == null
                  || node.get("documented_halt_minutes").isNull()
              ? 0L
              : number(node, "documented_halt_minutes");
      definitions.add(
          new BucketSummary(
              key,
              text(node, "root"),
              instant(node, "scheduled_start"),
              instant(node, "scheduled_end"),
              instant(node, "actual_end"),
              LocalDate.parse(text(node, "trading_date")),
              LocalDate.parse(text(node, "week_monday")),
              bool(node, "partial_range"),
              bool(node, "truncated"),
              bool(node, "has_candle"),
              new CoverageAssessment(
                  number(node, "expected_trading_minutes"),
                  number(node, "observed_minutes"),
                  number(node, "verified_no_trade_minutes"),
                  number(node, "scheduled_closure_minutes"),
                  number(node, "unknown_minutes"),
                  documentedHalt),
              Quality.valueOf(text(node, "quality"))));
    }
    return definitions;
  }

  static CoverageAssessment coverage(JsonNode node) {
    // Pre-halt payloads predate the documentedHalt key; absence means zero.
    long documentedHalt =
        node.get("documentedHalt") == null || node.get("documentedHalt").isNull()
            ? 0L
            : number(node, "documentedHalt");
    return new CoverageAssessment(
        number(node, "expected"),
        number(node, "observed"),
        number(node, "verifiedNoTrade"),
        number(node, "scheduledClosure"),
        number(node, "unknown"),
        documentedHalt);
  }

  private static JsonNode required(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    if (node == null || node.isNull()) {
      throw corrupt(field);
    }
    return node;
  }

  static void requireObject(JsonNode node, String field) {
    if (!node.isObject()) {
      throw corrupt(field);
    }
  }

  static JsonNode objectField(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isObject()) {
      throw corrupt(field);
    }
    return node;
  }

  static JsonNode array(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isArray()) {
      throw corrupt(field);
    }
    return node;
  }

  static String text(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isString() || node.asText().isBlank()) {
      throw corrupt(field);
    }
    return node.asText();
  }

  static String nullableText(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    if (node == null) {
      throw corrupt(field);
    }
    if (node.isNull()) {
      return null;
    }
    if (!node.isString() || node.asText().isBlank()) {
      throw corrupt(field);
    }
    return node.asText();
  }

  static long number(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isIntegralNumber() || !node.canConvertToLong() || node.asLong() < 0) {
      throw corrupt(field);
    }
    return node.asLong();
  }

  static Long nullableLong(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    if (node == null) {
      throw corrupt(field);
    }
    if (node.isNull()) {
      return null;
    }
    if (!node.isIntegralNumber() || !node.canConvertToLong() || node.asLong() < 0) {
      throw corrupt(field);
    }
    return node.asLong();
  }

  static boolean bool(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isBoolean()) {
      throw corrupt(field);
    }
    return node.asBoolean();
  }

  static Instant instant(JsonNode parent, String field) {
    return OffsetDateTime.parse(text(parent, field)).toInstant();
  }

  // Post-V009 payloads omit the rights-window keys; absence decodes to null like the
  // documented-halt precedent, while a present-but-corrupt value still throws.
  static Instant nullableInstant(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    if (node == null || node.isNull()) {
      return null;
    }
    return instant(parent, field);
  }

  static IllegalArgumentException corrupt(String field) {
    return new IllegalArgumentException("snapshot metadata field is invalid: " + field);
  }
}
