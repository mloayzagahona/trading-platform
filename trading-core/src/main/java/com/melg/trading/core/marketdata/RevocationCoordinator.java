package com.melg.trading.core.marketdata;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Records permanent local denials before asking the backing access authority to suspend readers.
 */
public final class RevocationCoordinator implements RevocationGate {
  @FunctionalInterface
  public interface Access {
    void suspend(RevocationScope scope, Instant effectiveAt);
  }

  @FunctionalInterface
  public interface RevocationLookup {
    boolean isRevoked(DatasetId datasetId);
  }

  private final Clock clock;
  private final Access access;
  private final DataAccessGate authorizations;
  private final RevocationLookup persisted;
  private final boolean durableLookup;
  private final ConcurrentMap<DatasetId, Instant> effectiveInstants = new ConcurrentHashMap<>();

  public RevocationCoordinator(Clock clock, Access access, DataAccessGate authorizations) {
    this(clock, access, authorizations, datasetId -> false, false);
  }

  public RevocationCoordinator(
      Clock clock, Access access, DataAccessGate authorizations, RevocationLookup persisted) {
    this(clock, access, authorizations, persisted, true);
  }

  private RevocationCoordinator(
      Clock clock,
      Access access,
      DataAccessGate authorizations,
      RevocationLookup persisted,
      boolean durableLookup) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.access = Objects.requireNonNull(access, "access");
    this.authorizations = Objects.requireNonNull(authorizations, "authorizations");
    this.persisted = Objects.requireNonNull(persisted, "persisted");
    this.durableLookup = durableLookup;
  }

  public void suspend(AccessScope authorization, Instant effectiveAt) {
    if (authorization == null
        || effectiveAt == null
        || authorization.datasetId() == null
        || authorization.datasetId().isBlank()) {
      throw new DataAccessDeniedException(DataAccessDeniedException.Reason.INVALID_REQUEST);
    }
    authorizations.require(authorization, clock.instant());
    RevocationScope scope = new RevocationScope(new DatasetId(authorization.datasetId()));
    Instant earliest =
        effectiveInstants.merge(
            scope.datasetId(),
            effectiveAt,
            (previous, requested) -> requested.isBefore(previous) ? requested : previous);
    access.suspend(scope, earliest);
  }

  /** Requires the backing authority to confirm the effective revocation before protected work. */
  public void requireDurablyEffective(DatasetId datasetId) {
    if (datasetId == null) {
      throw new DataAccessDeniedException(DataAccessDeniedException.Reason.INVALID_REQUEST);
    }
    if (durableLookup) {
      boolean durable;
      try {
        durable = persisted.isRevoked(datasetId);
      } catch (RuntimeException exception) {
        throw revoked();
      }
      if (!durable) {
        throw notEffective();
      }
      return;
    }
    Instant effectiveAt = effectiveInstants.get(datasetId);
    if (effectiveAt == null || clock.instant().isBefore(effectiveAt)) {
      throw notEffective();
    }
  }

  @Override
  public void requireActive(DatasetId datasetId) {
    Instant effectiveAt = effectiveInstants.get(datasetId);
    if (effectiveAt != null && !clock.instant().isBefore(effectiveAt)) {
      throw revoked();
    }
    boolean durable;
    try {
      durable = persisted.isRevoked(datasetId);
    } catch (RuntimeException exception) {
      throw revoked();
    }
    if (durable) {
      throw revoked();
    }
  }

  private static DataAccessDeniedException revoked() {
    return new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
  }

  private static DataAccessDeniedException notEffective() {
    return new DataAccessDeniedException(DataAccessDeniedException.Reason.NOT_EFFECTIVE);
  }
}
