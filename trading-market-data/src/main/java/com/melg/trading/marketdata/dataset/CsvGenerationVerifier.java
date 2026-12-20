package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.Inputs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;

final class CsvGenerationVerifier {
  private final Path root;

  CsvGenerationVerifier(Path root) {
    this.root = root;
  }

  Verified verify(DatasetId id, Inputs inputs, String expectedManifestDigest) {
    validateInputs(id, inputs);
    Path generation = root.resolve("snapshots").resolve(id.value());
    requireNoSymlink(generation);
    if (!Files.isDirectory(generation)) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot is not available");
    }
    Path snapshotPath = generation.resolve("snapshot.json");
    requireNoSymlink(snapshotPath);
    if (!Files.isRegularFile(snapshotPath)) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot is not available");
    }
    byte[] manifestBytes;
    try {
      manifestBytes = Files.readAllBytes(snapshotPath);
    } catch (IOException exception) {
      throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot manifest is unreadable");
    }
    String manifestDigest = CsvSnapshotManifest.digest(manifestBytes);
    if (expectedManifestDigest != null && !expectedManifestDigest.equals(manifestDigest)) {
      throw corrupt();
    }
    CsvSnapshotManifest manifest = CsvSnapshotManifest.parse(manifestBytes);
    verifyManifest(id, inputs, manifest);
    Path m1 = generation.resolve("m1");
    requireNoSymlink(m1);
    Path canonicalManifest = m1.resolve(CanonicalM1.MANIFEST_NAME);
    requireNoSymlink(canonicalManifest);
    if (!Files.isRegularFile(canonicalManifest)) {
      throw corrupt();
    }
    try {
      byte[] canonicalBytes = Files.readAllBytes(canonicalManifest);
      String actualCanonicalDigest = CsvSnapshotManifest.digest(canonicalBytes);
      if (!manifest.canonicalManifestDigest().equals(actualCanonicalDigest)) {
        throw corrupt();
      }
      JsonNode canonicalRoot = CanonicalM1.JSON.readTree(canonicalBytes);
      String canonicalLogical = text(canonicalRoot, "logicalDigest");
      String canonicalMetadata = text(canonicalRoot, "metadataDigest");
      if (!manifest.m1LogicalDigest().equals(canonicalLogical)
          || !manifest.metadataDigest().equals(canonicalMetadata)) {
        throw corrupt();
      }
      List<MinuteBar> rows;
      try (Stream<MinuteBar> stream = CanonicalM1.open(m1, inputs.marketData())) {
        rows = stream.toList();
      }
      return new Verified(manifest, List.copyOf(rows), manifestDigest);
    } catch (SnapshotException exception) {
      throw exception;
    } catch (IOException | RuntimeException exception) {
      throw corrupt();
    }
  }

  private static void verifyManifest(DatasetId id, Inputs inputs, CsvSnapshotManifest manifest) {
    if (!id.equals(manifest.datasetId()) || !inputs.profileId().equals(manifest.profileId())) {
      throw corrupt();
    }
    if (!inputs.policy().digest().equals(manifest.policyDigest())
        || !inputs.rights().reference().equals(manifest.rightsReference())
        || !inputs.coveredRange().startInclusive().equals(manifest.coverageStart())
        || !inputs.coveredRange().endExclusive().equals(manifest.coverageEnd())
        || !inputs.closedThrough().equals(manifest.closedThrough())
        || !inputs.calendars().isEmpty()
            && !calendarDigests(inputs.calendars()).equals(manifest.calendars())) {
      throw corrupt();
    }
    if (inputs.calendars().isEmpty() && !manifest.calendars().isEmpty()) {
      throw corrupt();
    }
    String metadataDigest = CanonicalM1.metadataDigest(inputs.marketData());
    if (!metadataDigest.equals(manifest.metadataDigest())) {
      throw corrupt();
    }
  }

  private static Map<String, String> calendarDigests(List<CalendarDefinition> calendars) {
    Map<String, String> output = new LinkedHashMap<>();
    for (CalendarDefinition calendar : calendars) {
      if (output.put(calendar.root(), calendar.digest()) != null) {
        throw corrupt();
      }
    }
    return output;
  }

  private static void validateInputs(DatasetId id, Inputs inputs) {
    if (!CsvSnapshotPointerCodec.safeComponent(inputs.profileId())
        || inputs.marketData() == null
        || inputs.calendars() == null
        || inputs.policy() == null
        || inputs.closedThrough() == null
        || inputs.coveredRange() == null
        || inputs.rights() == null) {
      throw corrupt();
    }
    if (id.value() == null || id.value().isBlank()) {
      throw corrupt();
    }
  }

  private void requireNoSymlink(Path path) {
    try {
      CanonicalM1.requireNoSymlinks(root, path);
    } catch (M1Exception exception) {
      throw corrupt();
    }
  }

  private static String text(JsonNode parent, String field) {
    JsonNode node = parent == null ? null : parent.get(field);
    if (node == null || !node.isString() || node.asText().isBlank()) {
      throw corrupt();
    }
    return node.asText();
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
  }

  record Verified(CsvSnapshotManifest manifest, List<MinuteBar> rows, String manifestDigest) {}
}
