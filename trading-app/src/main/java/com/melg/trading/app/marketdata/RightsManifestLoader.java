package com.melg.trading.app.marketdata;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Loads and validates the operator-maintained rights manifest that supplies authoritative
 * publication rights windows (SPEC-M1-LCG-001). Mirrors the pinned-calendar loader: strict YAML,
 * fail-loud on an unreadable or malformed document, and optional SHA-256 pinning. The manifest is
 * reference-keyed; an unknown reference resolves to no rights and fails closed downstream in the
 * publication validator.
 */
public final class RightsManifestLoader {
  // Jackson 3 defaults to ignoring unknown properties; the manifest demands strictness.
  private static final YAMLMapper MAPPER =
      YAMLMapper.builder()
          .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private RightsManifestLoader() {}

  /** Reads the manifest, rejecting unreadable files and entries with missing or invalid fields. */
  public static Map<String, PublicationEvidence.Rights> load(Path file) {
    Objects.requireNonNull(file, "file");
    if (!Files.isReadable(file)) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
    try {
      return parse(file, Files.readAllBytes(file));
    } catch (IOException e) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
  }

  /** Loads exactly the manifest bytes pinned by the expected SHA-256 digest. */
  public static Map<String, PublicationEvidence.Rights> loadPinned(
      Path file, String expectedDigest) {
    Objects.requireNonNull(file, "file");
    String normalized = validateDigest(file, expectedDigest);
    byte[] bytes;
    try {
      bytes = Files.readAllBytes(file);
    } catch (IOException e) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
    try {
      String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
      if (!actual.equals(normalized)) {
        throw new MarketDataInputException(
            file.toString(), null, "rights manifest digest mismatch");
      }
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
    return parse(file, bytes);
  }

  private static String validateDigest(Path file, String expectedDigest) {
    if (expectedDigest == null) {
      throw new MarketDataInputException(
          file.toString(), null, "rights manifest digest is invalid");
    }
    String normalized = expectedDigest.trim().toLowerCase(Locale.ROOT);
    if (!normalized.matches("[0-9a-f]{64}")) {
      throw new MarketDataInputException(
          file.toString(), null, "rights manifest digest is invalid");
    }
    return normalized;
  }

  private static Map<String, PublicationEvidence.Rights> parse(Path file, byte[] bytes) {
    RightsDocument document;
    try {
      document = MAPPER.readValue(bytes, RightsDocument.class);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(file.toString(), null, "rights manifest is malformed");
    }
    if (document == null || document.rights() == null || document.rights().isEmpty()) {
      throw new MarketDataInputException(
          file.toString(), null, "rights manifest requires at least one entry");
    }
    Map<String, PublicationEvidence.Rights> result = new LinkedHashMap<>();
    for (RightsEntryDocument entry : document.rights()) {
      PublicationEvidence.Rights rights = parseEntry(entry, file);
      if (result.put(rights.reference(), rights) != null) {
        throw new MarketDataInputException(file.toString(), null, "duplicate rights reference");
      }
    }
    return Map.copyOf(result);
  }

  private static PublicationEvidence.Rights parseEntry(RightsEntryDocument entry, Path file) {
    if (entry == null) {
      throw new MarketDataInputException(file.toString(), null, "rights entry is empty");
    }
    requireNonBlank(entry.reference(), "rights entry requires reference", file);
    requireNonBlank(entry.source(), "rights entry requires source", file);
    requireNonBlank(entry.account(), "rights entry requires account", file);
    Instant validFrom = parseInstant(entry.validFrom(), "validFrom", file);
    Instant validUntil = parseInstant(entry.validUntil(), "validUntil", file);
    if (!validUntil.isAfter(validFrom)) {
      throw new MarketDataInputException(file.toString(), null, "rights entry window is invalid");
    }
    return new PublicationEvidence.Rights(
        entry.reference(), entry.source(), entry.account(), validFrom, validUntil);
  }

  private static Instant parseInstant(String value, String field, Path file) {
    requireNonBlank(value, "rights entry requires " + field, file);
    try {
      return Instant.parse(value);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(file.toString(), null, "invalid " + field);
    }
  }

  private static void requireNonBlank(String value, String reason, Path file) {
    if (value == null || value.isBlank()) {
      throw new MarketDataInputException(file.toString(), null, reason);
    }
  }

  /** One rights entry of the manifest document. */
  @JsonIgnoreProperties(ignoreUnknown = false)
  record RightsEntryDocument(
      String reference, String source, String account, String validFrom, String validUntil) {}

  /** The rights manifest YAML document. */
  @JsonIgnoreProperties(ignoreUnknown = false)
  record RightsDocument(List<RightsEntryDocument> rights) {}
}
