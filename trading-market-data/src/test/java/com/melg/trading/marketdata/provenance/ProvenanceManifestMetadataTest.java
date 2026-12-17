package com.melg.trading.marketdata.provenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ProvenanceManifestMetadataTest {
  private static final String SHA256 =
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

  @TempDir Path dir;

  @Test
  void noCompositionManifestKeepsOriginalShape() throws Exception {
    var manifest = new ProvenanceManifest(SHA256, SHA256, SHA256, SHA256, "2026-01");
    new ProvenanceManifestWriter().write(manifest, dir);
    JsonNode json =
        JsonMapper.builder().build().readTree(Files.readString(dir.resolve("manifest.json")));
    assertEquals(
        List.of(
            "csvSha256",
            "instrumentMetadataSha256",
            "calendarSha256",
            "configurationSha256",
            "calendarVersion"),
        json.propertyNames().stream().toList());
  }

  @Test
  void composedManifestSerializesProfilesVersionsAndSortedBindings() throws Exception {
    var manifest =
        new ProvenanceManifest(
            SHA256,
            SHA256,
            SHA256,
            SHA256,
            "2026-01",
            List.of("TTFM_2027_POC_FIXED_H4_M15"),
            List.of("1"),
            List.of("1"),
            Map.of("ttfm.bias", "ttfm-detector", "ttfm.alignment", "ttfm-detector"));
    new ProvenanceManifestWriter().write(manifest, dir);
    JsonNode json =
        JsonMapper.builder().build().readTree(Files.readString(dir.resolve("manifest.json")));
    assertEquals(
        List.of("TTFM_2027_POC_FIXED_H4_M15"),
        List.of(json.get("enabledProfileIds").get(0).asString()));
    assertEquals("1", json.get("strategyApiVersions").get(0).asString());
    assertEquals("1", json.get("providerApiVersions").get(0).asString());
    assertEquals(
        List.of("ttfm.alignment", "ttfm.bias"),
        json.get("capabilityBindings").propertyNames().stream().toList());
  }

  @Test
  void validatesMetadataValuesAndCopiesDefensively() {
    var manifest =
        new ProvenanceManifest(
            SHA256,
            SHA256,
            SHA256,
            SHA256,
            "2026-01",
            List.of("p"),
            List.of("1"),
            List.of("1"),
            Map.of("cap", "provider"));
    assertThrows(UnsupportedOperationException.class, () -> manifest.enabledProfileIds().clear());
    assertThrows(
        UnsupportedOperationException.class, () -> manifest.capabilityBindings().put("a", "b"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ProvenanceManifest(
                SHA256, SHA256, SHA256, SHA256, "2026-01", List.of(" "), null, null, null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ProvenanceManifest(
                SHA256, SHA256, SHA256, SHA256, "2026-01", null, null, null, Map.of(" ", "p")));
    assertTrue(
        new ProvenanceManifest(SHA256, SHA256, SHA256, SHA256, "2026-01").enabledProfileIds()
            == null);
    assertFalse(manifest.capabilityBindings().isEmpty());
  }
}
