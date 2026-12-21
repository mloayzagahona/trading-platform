package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.dataset.CsvGenerationVerifier.Verified;
import com.melg.trading.marketdata.dataset.CsvSnapshotPointerCodec.Pointer;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** Explicit CSV snapshot repository with immutable pins and verified canonical artifacts. */
public final class CanonicalCsvSnapshotRepository implements SnapshotRepository {
  private final Path root;
  private final CsvRepositoryAuthorization authorization;
  private final CsvGenerationVerifier verifier;
  private final RevocationGate revocations;

  public CanonicalCsvSnapshotRepository(
      Path root, Consumer<String> authorizeProfile, Function<DatasetId, Inputs> authorizeDataset) {
    this(root, authorizeProfile, authorizeDataset, RevocationGate.NONE);
  }

  public CanonicalCsvSnapshotRepository(
      Path root,
      Consumer<String> authorizeProfile,
      Function<DatasetId, Inputs> authorizeDataset,
      RevocationGate revocations) {
    this.root = Objects.requireNonNull(root, "root");
    this.revocations = Objects.requireNonNull(revocations, "revocations");
    this.authorization =
        new CsvRepositoryAuthorization(authorizeProfile, authorizeDataset, revocations);
    this.verifier = new CsvGenerationVerifier(root);
  }

  @Override
  public SnapshotHandle openCurrent(String profileId) {
    if (!CsvSnapshotPointerCodec.safeComponent(profileId)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    authorization.authorizeProfile(profileId);
    Pointer pointer = CsvSnapshotPointerCodec.read(root, profileId);
    Inputs inputs = authorization.authorize(pointer.datasetId());
    if (!profileId.equals(inputs.profileId())) {
      throw corrupt();
    }
    Verified verified = verifier.verify(pointer.datasetId(), inputs, pointer.manifestDigest());
    return materialize(pointer.datasetId(), inputs, verified);
  }

  @Override
  public SnapshotHandle open(DatasetId id) {
    if (id == null || !CsvSnapshotPointerCodec.safeComponent(id.value())) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot identity is missing");
    }
    Inputs inputs = authorization.authorize(id);
    Verified verified = verifier.verify(id, inputs, null);
    return materialize(id, inputs, verified);
  }

  /** Opens and verifies a generation for reconciliation without moving any player pointer. */
  public VerifiedGeneration openVerified(DatasetId id) {
    if (id == null || !CsvSnapshotPointerCodec.safeComponent(id.value())) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot identity is missing");
    }
    Inputs inputs = authorization.authorize(id);
    Verified verified = verifier.verify(id, inputs, null);
    SnapshotHandle handle = materialize(id, inputs, verified);
    Optional<DbBinding> database =
        verified
            .manifest()
            .database()
            .map(binding -> new DbBinding(binding.datasetId(), binding.contentDigest()));
    return new VerifiedGeneration(handle, verified.manifestDigest(), database);
  }

  private SnapshotHandle materialize(DatasetId id, Inputs inputs, Verified verified) {
    revocations.requireReadable(id);
    try {
      return CsvSnapshotMaterializer.materialize(
          id, inputs, verified.manifest(), verified.rows(), revocations);
    } catch (SnapshotException exception) {
      if ("MD_SNAPSHOT_CORRUPT".equals(exception.category())) {
        throw exception;
      }
      throw corrupt();
    } catch (RuntimeException exception) {
      throw corrupt();
    }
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
}
