package com.melg.trading.marketdata.provenance;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * The run provenance manifest payload: SHA-256 identities of the CSV, the instrument metadata, the
 * calendar, and the effective validated configuration, plus the calendar version.
 */
public record ProvenanceManifest(
    String csvSha256,
    String instrumentMetadataSha256,
    String calendarSha256,
    String configurationSha256,
    String calendarVersion) {

  /**
   * Factory method that hashes the declared inputs into their manifest identities.
   *
   * @throws MarketDataInputException when a declared file cannot be read
   */
  public static ProvenanceManifest of(
      Path csvFile,
      Path instrumentMetadataFile,
      Path calendarFile,
      String effectiveConfiguration,
      String calendarVersion) {
    return new ProvenanceManifest(
        hashFile(csvFile),
        hashFile(instrumentMetadataFile),
        hashFile(calendarFile),
        hashText(effectiveConfiguration),
        calendarVersion);
  }

  public ProvenanceManifest {
    requireSha256(csvSha256, "csvSha256");
    requireSha256(instrumentMetadataSha256, "instrumentMetadataSha256");
    requireSha256(calendarSha256, "calendarSha256");
    requireSha256(configurationSha256, "configurationSha256");
    if (calendarVersion == null || calendarVersion.isBlank()) {
      throw new IllegalArgumentException("calendarVersion must not be blank");
    }
  }

  private static void requireSha256(String value, String property) {
    if (value == null || !value.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException(
          property + " must be a lowercase SHA-256 hex digest: " + value);
    }
  }

  private static String hashFile(Path file) {
    try (InputStream in = Files.newInputStream(file);
        DigestInputStream digested = new DigestInputStream(in, newDigest())) {
      digested.transferTo(OutputStream.nullOutputStream());
      return HexFormat.of().formatHex(digested.getMessageDigest().digest());
    } catch (IOException e) {
      throw new MarketDataInputException(
          file.toString(), null, "file is missing or unreadable: " + e.getMessage());
    }
  }

  private static String hashText(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("effective configuration must not be blank");
    }
    return HexFormat.of().formatHex(newDigest().digest(value.getBytes(StandardCharsets.UTF_8)));
  }

  private static MessageDigest newDigest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
