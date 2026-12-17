package com.melg.trading.backtesting.reporting;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** SHA-256 helpers for canonical result and semantic configuration hashing. */
public final class CanonicalHasher {
  private CanonicalHasher() {}

  public static String sha256(String text) {
    return HexFormat.of().formatHex(digest().digest(text.getBytes(StandardCharsets.UTF_8)));
  }

  public static String hashArtifacts(List<NamedBytes> parts) {
    MessageDigest digest = digest();
    for (NamedBytes part : parts) {
      byte[] name = part.name().getBytes(StandardCharsets.UTF_8);
      byte[] content = part.content();
      digest.update((name.length + ":" + content.length + ":").getBytes(StandardCharsets.UTF_8));
      digest.update(name);
      digest.update(content);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  public record NamedBytes(String name, byte[] content) {
    public NamedBytes {
      if (name == null || name.isBlank() || content == null) {
        throw new IllegalArgumentException("named bytes require nonblank name and content");
      }
    }
  }

  private static MessageDigest digest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
