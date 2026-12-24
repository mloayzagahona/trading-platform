package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RightsManifestLoaderTest {
  private static final String VALID_MANIFEST =
      """
      rights:
        - reference: "REF-A/2026-11-03"
          source: "massive"
          account: "account-a"
          validFrom: "2026-11-03T00:00:00Z"
          validUntil: "2027-11-24T00:00:00Z"
        - reference: "REF-B/2026-11-03"
          source: "massive"
          account: "account-b"
          validFrom: "2026-11-03T00:00:00Z"
          validUntil: "2027-11-24T00:00:00Z"
      """;

  @TempDir Path dir;

  @Test
  void loadsValidManifestIntoReferenceKeyedRights() throws IOException {
    Map<String, PublicationEvidence.Rights> rights =
        RightsManifestLoader.load(write(VALID_MANIFEST));

    assertEquals(
        Map.of(
            "REF-A/2026-11-03",
            new PublicationEvidence.Rights(
                "REF-A/2026-11-03",
                "massive",
                "account-a",
                Instant.parse("2026-11-03T00:00:00Z"),
                Instant.parse("2027-11-24T00:00:00Z")),
            "REF-B/2026-11-03",
            new PublicationEvidence.Rights(
                "REF-B/2026-11-03",
                "massive",
                "account-b",
                Instant.parse("2026-11-03T00:00:00Z"),
                Instant.parse("2027-11-24T00:00:00Z"))),
        rights);
  }

  @Test
  void rejectsMissingFile() {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.load(dir.resolve("absent.yaml")));

    assertTrue(failure.diagnostic().contains("file is missing or unreadable"));
    assertEquals(dir.resolve("absent.yaml").toString(), failure.file());
  }

  @Test
  void rejectsUnknownProperties() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.load(write(VALID_MANIFEST + "unexpected: value\n")));

    assertTrue(failure.diagnostic().contains("Unrecognized property"));
  }

  @Test
  void rejectsMissingSource() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A/2026-11-03"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                        """)));

    assertTrue(failure.diagnostic().contains("rights entry requires source"));
  }

  @Test
  void rejectsInvalidInstant() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        VALID_MANIFEST.replace(
                            "validFrom: \"2026-11-03T00:00:00Z\"",
                            "validFrom: \"not-an-instant\""))));

    assertTrue(failure.diagnostic().contains("invalid validFrom"));
  }

  @Test
  void rejectsDuplicateReferences() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-DUP"
                            source: "massive"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                          - reference: "REF-DUP"
                            source: "massive"
                            account: "account-b"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                        """)));

    assertTrue(failure.diagnostic().contains("duplicate rights reference"));
  }

  @Test
  void loadPinnedAcceptsMatchingDigest() throws IOException {
    Path file = write(VALID_MANIFEST);

    Map<String, PublicationEvidence.Rights> rights =
        RightsManifestLoader.loadPinned(file, sha256Hex(file));

    assertEquals(2, rights.size());
    assertTrue(rights.containsKey("REF-A/2026-11-03"));
  }

  @Test
  void loadPinnedRejectsDigestMismatch() throws IOException {
    Path file = write(VALID_MANIFEST);

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.loadPinned(file, "0".repeat(64)));

    assertTrue(failure.diagnostic().contains("rights manifest digest mismatch"));
    assertEquals(file.toString(), failure.file());
  }

  private Path write(String content) throws IOException {
    Path file = dir.resolve("rights.yaml");
    Files.writeString(file, content);
    return file;
  }

  private static String sha256Hex(Path file) throws IOException {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }
}
