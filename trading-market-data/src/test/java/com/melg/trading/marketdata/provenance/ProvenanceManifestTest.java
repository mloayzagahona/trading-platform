package com.melg.trading.marketdata.provenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProvenanceManifestTest {
  private static final String SHA256_OF_ABC =
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

  @TempDir Path dir;

  @Test
  void hashesDeclaredInputsWithSha256() throws Exception {
    Path csv = write("bars.csv", "abc");

    ProvenanceManifest manifest =
        ProvenanceManifest.of(csv, csv, csv, "effective-configuration", "2026-01");

    assertEquals(SHA256_OF_ABC, manifest.csvSha256());
    assertEquals(SHA256_OF_ABC, manifest.instrumentMetadataSha256());
    assertEquals(SHA256_OF_ABC, manifest.calendarSha256());
    assertEquals(
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest("effective-configuration".getBytes(StandardCharsets.UTF_8))),
        manifest.configurationSha256());
    assertEquals("2026-01", manifest.calendarVersion());
  }

  @Test
  void rejectsUnreadableInputFile() {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                ProvenanceManifest.of(
                    dir.resolve("absent.csv"),
                    dir.resolve("absent.csv"),
                    dir.resolve("absent.csv"),
                    "effective-configuration",
                    "2026-01"));

    assertTrue(failure.diagnostic().contains("file is missing or unreadable"));
  }

  @Test
  void rejectsBlankEffectiveConfiguration() throws IOException {
    Path csv = write("bars.csv", "abc");

    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () -> ProvenanceManifest.of(csv, csv, csv, "  ", "2026-01"));

    assertTrue(failure.getMessage().contains("effective configuration must not be blank"));
  }

  @Test
  void rejectsInvalidIdentities() throws IOException {
    Path csv = write("bars.csv", "abc");
    ProvenanceManifest manifest =
        ProvenanceManifest.of(csv, csv, csv, "effective-configuration", "2026-01");

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ProvenanceManifest(
                "XYZ",
                manifest.instrumentMetadataSha256(),
                manifest.calendarSha256(),
                manifest.configurationSha256(),
                manifest.calendarVersion()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ProvenanceManifest(
                manifest.csvSha256(),
                manifest.instrumentMetadataSha256(),
                manifest.calendarSha256(),
                manifest.configurationSha256(),
                " "));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ProvenanceManifest(
                manifest.csvSha256(),
                manifest.instrumentMetadataSha256(),
                manifest.calendarSha256(),
                manifest.configurationSha256(),
                null));
  }

  private Path write(String name, String content) throws IOException {
    return Files.writeString(dir.resolve(name), content);
  }
}
