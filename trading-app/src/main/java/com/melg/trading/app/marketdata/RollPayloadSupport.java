package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.SnapshotException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import tools.jackson.databind.json.JsonMapper;

/** Shared JSON, canonical field, and digest support for roll payloads. */
final class RollPayloadSupport {
  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String DECISIONS_PREFIX = "d4-decisions/v1\n";
  static final String ELIGIBILITY_PREFIX = "d4-eligibility/v1\n";
  static final String ATTESTATION_PREFIX = "d4-roll-attestation/v1\n";

  private RollPayloadSupport() {}

  static void nullable(StringBuilder sb, String name, String value) {
    if (value == null) {
      field(sb, name, "N");
    } else {
      field(sb, name, "S:" + value);
    }
  }

  static void nullableLong(StringBuilder sb, String name, Long value) {
    if (value == null) {
      field(sb, name, "N");
    } else {
      field(sb, name, "I:" + value);
    }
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

  static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_ROLL_INVALID", reason);
  }
}
