package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Locale;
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
    String sentinel = "raw-unknown-property-sentinel";
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(VALID_MANIFEST + "unexpected: \"" + sentinel + "\"\n")));

    assertTrue(failure.diagnostic().contains("rights manifest is malformed"), failure.diagnostic());
    assertFalse(failure.diagnostic().contains(sentinel), failure.diagnostic());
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
    String rawValue = "not-an-instant";
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        VALID_MANIFEST.replace(
                            "validFrom: \"2026-11-03T00:00:00Z\"",
                            "validFrom: \"" + rawValue + "\""))));

    assertTrue(failure.diagnostic().contains("invalid validFrom"), failure.diagnostic());
    assertFalse(failure.diagnostic().contains(rawValue), failure.diagnostic());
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

  @Test
  void rejectsEmptyRightsListAndEmptyDocument() throws IOException {
    MarketDataInputException emptyList =
        assertThrows(
            MarketDataInputException.class, () -> RightsManifestLoader.load(write("rights: []\n")));
    assertTrue(
        emptyList.diagnostic().contains("rights manifest requires at least one entry"),
        emptyList.diagnostic());

    MarketDataInputException emptyDocument =
        assertThrows(
            MarketDataInputException.class, () -> RightsManifestLoader.load(write("{}\n")));
    assertTrue(
        emptyDocument.diagnostic().contains("rights manifest requires at least one entry"),
        emptyDocument.diagnostic());
  }

  @Test
  void rejectsMissingRequiredFields() throws IOException {
    MarketDataInputException missingReference =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - source: "massive"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                        """)));
    assertTrue(
        missingReference.diagnostic().contains("rights entry requires reference"),
        missingReference.diagnostic());

    MarketDataInputException missingAccount =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                        """)));
    assertTrue(
        missingAccount.diagnostic().contains("rights entry requires account"),
        missingAccount.diagnostic());

    MarketDataInputException missingValidUntil =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                        """)));
    assertTrue(
        missingValidUntil.diagnostic().contains("rights entry requires validUntil"),
        missingValidUntil.diagnostic());

    MarketDataInputException missingValidFrom =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "account-a"
                            validUntil: "2027-11-24T00:00:00Z"
                        """)));
    assertTrue(
        missingValidFrom.diagnostic().contains("rights entry requires validFrom"),
        missingValidFrom.diagnostic());
  }

  @Test
  void rejectsMalformedYamlSyntax() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.load(write("rights: [unclosed\n")));

    assertTrue(failure.diagnostic().contains("rights manifest is malformed"), failure.diagnostic());
  }

  @Test
  void rejectsUnknownPropertyInsideEntry() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2027-11-24T00:00:00Z"
                            unexpected: "raw-entry-sentinel"
                        """)));

    assertTrue(failure.diagnostic().contains("rights manifest is malformed"), failure.diagnostic());
  }

  @Test
  void rejectsInvertedAndZeroWidthWindow() throws IOException {
    MarketDataInputException inverted =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "account-a"
                            validFrom: "2027-11-24T00:00:00Z"
                            validUntil: "2026-11-03T00:00:00Z"
                        """)));
    assertTrue(
        inverted.diagnostic().contains("rights entry window is invalid"), inverted.diagnostic());

    MarketDataInputException zeroWidth =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "account-a"
                            validFrom: "2026-11-03T00:00:00Z"
                            validUntil: "2026-11-03T00:00:00Z"
                        """)));
    assertTrue(
        zeroWidth.diagnostic().contains("rights entry window is invalid"), zeroWidth.diagnostic());
  }

  @Test
  void loadPinnedRejectsInvalidDigestFormat() throws IOException {
    Path file = write(VALID_MANIFEST);

    for (String digest : new String[] {null, "", "   ", "abc", "g".repeat(64)}) {
      MarketDataInputException failure =
          assertThrows(
              MarketDataInputException.class, () -> RightsManifestLoader.loadPinned(file, digest));
      assertTrue(
          failure.diagnostic().contains("rights manifest digest is invalid"), failure.diagnostic());
    }
  }

  @Test
  void loadPinnedAcceptsUppercaseDigestWithSurroundingWhitespace() throws IOException {
    Path file = write(VALID_MANIFEST);
    String digest = "  " + sha256Hex(file).toUpperCase(Locale.ROOT) + "\n";

    Map<String, PublicationEvidence.Rights> rights = RightsManifestLoader.loadPinned(file, digest);

    assertEquals(2, rights.size());
    assertTrue(rights.containsKey("REF-A/2026-11-03"));
  }

  @Test
  void loadPinnedRejectsMissingFile() {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.loadPinned(dir.resolve("absent.yaml"), "0".repeat(64)));

    assertTrue(
        failure.diagnostic().contains("file is missing or unreadable"), failure.diagnostic());
  }

  @Test
  void loadPinnedRejectsMalformedContentWithMatchingDigest() throws IOException {
    Path file = write("rights: [unclosed\n");

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> RightsManifestLoader.loadPinned(file, sha256Hex(file)));

    assertTrue(failure.diagnostic().contains("rights manifest is malformed"), failure.diagnostic());
  }

  @Test
  void sanitizesSentinelsFromDiagnostics() throws IOException {
    String sentinelAccount = "account-sentinel-value";
    String rawValue = "raw-malformed-sentinel";

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                RightsManifestLoader.load(
                    write(
                        """
                        rights:
                          - reference: "REF-A"
                            source: "massive"
                            account: "%s"
                            validFrom: "%s"
                            validUntil: "2027-11-24T00:00:00Z"
                        """
                            .formatted(sentinelAccount, rawValue))));

    assertFalse(failure.diagnostic().contains(sentinelAccount), failure.diagnostic());
    assertFalse(failure.diagnostic().contains(rawValue), failure.diagnostic());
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
