package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;

/** Explicit CSV snapshot repository with immutable pins and verified canonical artifacts. */
public final class CanonicalCsvSnapshotRepository implements SnapshotRepository {
  private final Path root;
  private final Consumer<String> authorizeProfile;
  private final Function<DatasetId, Inputs> authorizeDataset;

  public CanonicalCsvSnapshotRepository(
      Path root, Consumer<String> authorizeProfile, Function<DatasetId, Inputs> authorizeDataset) {
    this.root = Objects.requireNonNull(root, "root");
    this.authorizeProfile = Objects.requireNonNull(authorizeProfile, "authorizeProfile");
    this.authorizeDataset = Objects.requireNonNull(authorizeDataset, "authorizeDataset");
  }

  @Override
  public SnapshotHandle openCurrent(String profileId) {
    if (!safeComponent(profileId)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    authorizeProfile(profileId);
    CsvSnapshotManifest.Pointer pointer = readPointer(profileId);
    Inputs inputs = authorize(pointer.datasetId());
    Verified verified = verify(pointer.datasetId(), inputs, pointer.manifestDigest());
    return materialize(pointer.datasetId(), inputs, verified);
  }

  @Override
  public SnapshotHandle open(DatasetId id) {
    if (id == null || !safeComponent(id.value())) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot identity is missing");
    }
    Inputs inputs = authorize(id);
    Verified verified = verify(id, inputs, null);
    return materialize(id, inputs, verified);
  }

  /** Opens and verifies a generation for reconciliation without moving any player pointer. */
  public VerifiedGeneration openVerified(DatasetId id) {
    if (id == null || !safeComponent(id.value())) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot identity is missing");
    }
    Inputs inputs = authorize(id);
    Verified verified = verify(id, inputs, null);
    SnapshotHandle handle = materialize(id, inputs, verified);
    Optional<DbBinding> database =
        verified
            .manifest()
            .database()
            .map(binding -> new DbBinding(binding.datasetId(), binding.contentDigest()));
    return new VerifiedGeneration(handle, verified.manifestDigest(), database);
  }

  private void authorizeProfile(String profileId) {
    try {
      authorizeProfile.accept(profileId);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY profile authorization denied");
    }
  }

  private Inputs authorize(DatasetId id) {
    Inputs inputs;
    try {
      inputs = authorizeDataset.apply(id);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    if (inputs == null) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    return inputs;
  }

  private CsvSnapshotManifest.Pointer readPointer(String profileId) {
    Path pointerPath = root.resolve("profiles").resolve(profileId).resolve("current.json");
    requireNoSymlink(pointerPath);
    if (!Files.isRegularFile(pointerPath)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile has no current snapshot");
    }
    try {
      CsvSnapshotManifest.Pointer pointer =
          CsvSnapshotManifest.parsePointer(Files.readAllBytes(pointerPath));
      if (!safeComponent(pointer.datasetId().value())) {
        throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is corrupt");
      }
      return pointer;
    } catch (IOException exception) {
      throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is unreadable");
    }
  }

  private Verified verify(DatasetId id, Inputs inputs, String expectedManifestDigest) {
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
    if (!safeComponent(inputs.profileId())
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

  private static SnapshotHandle materialize(DatasetId id, Inputs inputs, Verified verified) {
    try {
      return CsvSnapshotMaterializer.materialize(id, inputs, verified.manifest(), verified.rows());
    } catch (SnapshotException exception) {
      if ("MD_SNAPSHOT_CORRUPT".equals(exception.category())) {
        throw exception;
      }
      throw corrupt();
    } catch (RuntimeException exception) {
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

  private static boolean safeComponent(String value) {
    return value != null
        && !value.isBlank()
        && !value.equals(".")
        && !value.equals("..")
        && value.indexOf('/') < 0
        && value.indexOf('\\') < 0
        && value.indexOf('\0') < 0;
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
  }

  /** Trusted inputs returned by the host after authorizing the exact dataset scope. */
  public record Inputs(
      String profileId,
      MarketDataMetadata marketData,
      List<CalendarDefinition> calendars,
      RollPolicy policy,
      Instant closedThrough,
      PlannedRange coveredRange,
      Rights rights) {
    public Inputs {
      Objects.requireNonNull(profileId, "profileId");
      Objects.requireNonNull(marketData, "marketData");
      calendars = List.copyOf(Objects.requireNonNull(calendars, "calendars"));
      Objects.requireNonNull(policy, "policy");
      Objects.requireNonNull(closedThrough, "closedThrough");
      Objects.requireNonNull(coveredRange, "coveredRange");
      Objects.requireNonNull(rights, "rights");
    }
  }

  public record DbBinding(DatasetId datasetId, String contentDigest) {
    public DbBinding {
      Objects.requireNonNull(datasetId, "datasetId");
      Objects.requireNonNull(contentDigest, "contentDigest");
    }
  }

  public record VerifiedGeneration(
      SnapshotHandle handle, String manifestDigest, Optional<DbBinding> database)
      implements AutoCloseable {
    public VerifiedGeneration {
      Objects.requireNonNull(handle, "handle");
      Objects.requireNonNull(manifestDigest, "manifestDigest");
      Objects.requireNonNull(database, "database");
    }

    @Override
    public void close() {
      handle.close();
    }
  }

  private record Verified(
      CsvSnapshotManifest manifest, List<MinuteBar> rows, String manifestDigest) {}
}
