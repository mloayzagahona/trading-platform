package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.CalendarInfo;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.DbBinding;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.VerifiedGeneration;
import com.melg.trading.marketdata.dataset.DerivativeCsvPointer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/** Verifies committed DB evidence and reconciles only the derivative CSV profile pointer. */
public final class CsvPointerReconciler {
  public enum Outcome {
    UPDATED,
    ALREADY_CURRENT
  }

  @FunctionalInterface
  public interface StoreAuthorization {
    void require(String profileId, DatasetId csvTargetId);
  }

  private final SnapshotRepository db;
  private final CanonicalCsvSnapshotRepository csv;
  private final DerivativeCsvPointer pointer;
  private final StoreAuthorization authorizeStore;
  private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();

  public CsvPointerReconciler(
      SnapshotRepository db,
      CanonicalCsvSnapshotRepository csv,
      DerivativeCsvPointer pointer,
      StoreAuthorization authorizeStore) {
    this.db = Objects.requireNonNull(db, "db");
    this.csv = Objects.requireNonNull(csv, "csv");
    this.pointer = Objects.requireNonNull(pointer, "pointer");
    this.authorizeStore = Objects.requireNonNull(authorizeStore, "authorizeStore");
  }

  public Outcome reconcile(
      String profileId, DatasetId committedDbId, String expectedEvidence, DatasetId csvTargetId) {
    if (profileId == null
        || profileId.isBlank()
        || committedDbId == null
        || csvTargetId == null
        || expectedEvidence == null
        || expectedEvidence.isBlank()) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "reconciliation input is incomplete");
    }
    ReentrantLock lock = locks.computeIfAbsent(profileId, _ -> new ReentrantLock());
    lock.lock();
    try {
      SnapshotMetadata dbMetadata = readDbEvidence(profileId, committedDbId, expectedEvidence);
      String manifestDigest =
          verifyCsvTarget(profileId, committedDbId, expectedEvidence, csvTargetId, dbMetadata);
      requireStore(profileId, csvTargetId);
      boolean changed;
      try {
        changed = pointer.replace(profileId, csvTargetId, manifestDigest);
      } catch (SnapshotException exception) {
        throw exception;
      } catch (RuntimeException exception) {
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "CSV pointer update failed");
      }
      return changed ? Outcome.UPDATED : Outcome.ALREADY_CURRENT;
    } finally {
      lock.unlock();
    }
  }

  private SnapshotMetadata readDbEvidence(
      String profileId, DatasetId committedDbId, String expectedEvidence) {
    try (SnapshotHandle handle = db.openCurrent(profileId)) {
      if (!handle.id().equals(committedDbId)) {
        throw conflict("database current generation differs from reconciled generation");
      }
      SnapshotMetadata metadata = handle.metadata();
      if (metadata == null || !profileId.equals(metadata.profileId())) {
        throw conflict("database snapshot profile differs from reconciled profile");
      }
      if (!expectedEvidence.equals(metadata.contentDigest())) {
        throw conflict("committed database evidence differs from expected evidence");
      }
      return metadata;
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "database snapshot unavailable");
    }
  }

  private String verifyCsvTarget(
      String profileId,
      DatasetId committedDbId,
      String expectedEvidence,
      DatasetId csvTargetId,
      SnapshotMetadata dbMetadata) {
    try (VerifiedGeneration verified = csv.openVerified(csvTargetId)) {
      SnapshotHandle handle = verified.handle();
      if (!handle.id().equals(csvTargetId)) {
        throw conflict("CSV target generation differs from requested generation");
      }
      SnapshotMetadata csvMetadata = handle.metadata();
      if (csvMetadata == null || !profileId.equals(csvMetadata.profileId())) {
        throw conflict("CSV target profile differs from reconciled profile");
      }
      Optional<DbBinding> database = verified.database();
      if (database.isEmpty()
          || !database.get().datasetId().equals(committedDbId)
          || !database.get().contentDigest().equals(expectedEvidence)) {
        throw conflict("CSV target is not bound to committed database evidence");
      }
      requireSameSemantics(dbMetadata, csvMetadata);
      if (verified.manifestDigest() == null || verified.manifestDigest().isBlank()) {
        throw conflict("CSV target manifest digest is missing");
      }
      return verified.manifestDigest();
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "CSV target verification failed");
    }
  }

  private static void requireSameSemantics(
      SnapshotMetadata dbMetadata, SnapshotMetadata csvMetadata) {
    if (!Objects.equals(dbMetadata.m1LogicalDigest(), csvMetadata.m1LogicalDigest())) {
      throw conflict("CSV target logical M1 differs from committed database");
    }
    if (!Objects.equals(dbMetadata.policyDigest(), csvMetadata.policyDigest())) {
      throw conflict("CSV target roll policy differs from committed database");
    }
    if (!Objects.equals(dbMetadata.sourceIdentity(), csvMetadata.sourceIdentity())
        || !Objects.equals(dbMetadata.rightsReference(), csvMetadata.rightsReference())
        || !Objects.equals(dbMetadata.rightsSource(), csvMetadata.rightsSource())
        || !Objects.equals(dbMetadata.rightsAccount(), csvMetadata.rightsAccount())
        || !Objects.equals(dbMetadata.rightsValidFrom(), csvMetadata.rightsValidFrom())
        || !Objects.equals(dbMetadata.rightsValidUntil(), csvMetadata.rightsValidUntil())) {
      throw conflict("CSV target rights binding differs from committed database");
    }
    if (!calendarMap(dbMetadata.calendars()).equals(calendarMap(csvMetadata.calendars()))) {
      throw conflict("CSV target calendar differs from committed database");
    }
  }

  private static Map<String, CalendarInfo> calendarMap(List<CalendarInfo> calendars) {
    Map<String, CalendarInfo> result = new LinkedHashMap<>();
    for (CalendarInfo calendar : calendars) {
      if (result.put(calendar.root(), calendar) != null) {
        throw conflict("snapshot calendar roots are duplicated");
      }
    }
    return result;
  }

  private void requireStore(String profileId, DatasetId csvTargetId) {
    try {
      authorizeStore.require(profileId, csvTargetId);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "STORE authorization denied");
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "STORE authorization denied");
    }
  }

  private static SnapshotException conflict(String reason) {
    return new SnapshotException("MD_PUBLICATION_CONFLICT", reason);
  }
}
