package com.melg.trading.app.marketdata;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/** Canonical field encoding and SHA-256 support for aggregate digests. */
final class AggregateDigestSupport {
  static final String MAPPING_PREFIX = "d4-mapping/v1\n";
  static final String PARITY_PREFIX = "d4-parity/v1\n";

  private AggregateDigestSupport() {}

  static int frameOrder(String frame) {
    return switch (frame) {
      case "M1" -> 0;
      case "M5" -> 1;
      case "M15" -> 2;
      case "M30" -> 3;
      case "H1" -> 4;
      case "H4" -> 5;
      case "D1" -> 6;
      case "W1" -> 7;
      default -> 8;
    };
  }

  static void nullableInstant(StringBuilder sb, String name, Instant value) {
    if (value == null) {
      field(sb, name, "N");
    } else {
      field(sb, name, "T:" + value);
    }
  }

  static void nullableInteger(StringBuilder sb, String name, Long value) {
    if (value == null) {
      field(sb, name, "N");
    } else {
      field(sb, name, "I:" + value);
    }
  }

  static void nullableDecimal(StringBuilder sb, String name, BigDecimal value) {
    if (value == null) {
      field(sb, name, "N");
    } else {
      field(sb, name, "D:" + canonicalDecimal(value));
    }
  }

  static String canonicalDecimal(BigDecimal value) {
    BigDecimal normalized = value.stripTrailingZeros();
    if (normalized.signum() == 0) {
      return "0";
    }
    return normalized.toPlainString();
  }

  static void field(StringBuilder sb, String name, String value) {
    sb.append(name).append('=').append(value.length()).append(':').append(value).append('\n');
  }

  static String sha256(String payload) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 unavailable", exception);
    }
  }
}
