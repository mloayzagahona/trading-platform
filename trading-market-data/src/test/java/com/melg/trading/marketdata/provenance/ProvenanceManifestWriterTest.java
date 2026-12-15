package com.melg.trading.marketdata.provenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ProvenanceManifestWriterTest {
  private static final String SHA256 =
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
  private static final ProvenanceManifest MANIFEST =
      new ProvenanceManifest(SHA256, SHA256, SHA256, SHA256, "2026-01");

  @TempDir Path dir;

  @Test
  void writesManifestAtomicallyAndLeavesNoTemporaryFiles() throws IOException {
    new ProvenanceManifestWriter().write(MANIFEST, dir);

    Path manifestFile = dir.resolve("manifest.json");
    assertTrue(Files.isReadable(manifestFile));
    String content = Files.readString(manifestFile);
    assertTrue(content.endsWith("\n"), "manifest must end with a newline");
    JsonNode json = JsonMapper.builder().build().readTree(content);
    assertEquals(SHA256, json.get("csvSha256").asString());
    assertEquals(SHA256, json.get("instrumentMetadataSha256").asString());
    assertEquals(SHA256, json.get("calendarSha256").asString());
    assertEquals(SHA256, json.get("configurationSha256").asString());
    assertEquals("2026-01", json.get("calendarVersion").asString());
    assertEquals(
        List.of("manifest.json"),
        Files.list(dir).map(Path::getFileName).map(Path::toString).sorted().toList());
  }

  @Test
  void replacesAnExistingManifest() throws IOException {
    ProvenanceManifestWriter writer = new ProvenanceManifestWriter();
    writer.write(MANIFEST, dir);
    ProvenanceManifest replacement =
        new ProvenanceManifest(SHA256, SHA256, SHA256, SHA256, "2026-02");

    writer.write(replacement, dir);

    JsonNode json =
        JsonMapper.builder().build().readTree(Files.readString(dir.resolve("manifest.json")));
    assertEquals("2026-02", json.get("calendarVersion").asString());
    assertEquals(1, Files.list(dir).count());
  }

  @Test
  void writeFailureLeavesNoPartialArtifacts() throws IOException {
    ProvenanceManifestWriter writer = new ProvenanceManifestWriter();

    assertThrows(IOException.class, () -> writer.write(MANIFEST, dir.resolve("absent-results")));
    Path notADirectory = Files.writeString(dir.resolve("not-a-directory"), "x");
    assertThrows(IOException.class, () -> writer.write(MANIFEST, notADirectory));

    assertEquals(
        List.of("not-a-directory"),
        Files.list(dir).map(Path::getFileName).map(Path::toString).toList());
  }
}
