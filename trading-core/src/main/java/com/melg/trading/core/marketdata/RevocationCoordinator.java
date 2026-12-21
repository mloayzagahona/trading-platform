package com.melg.trading.core.marketdata;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Records local denials before asking the backing access authority to suspend readers. */
public final class RevocationCoordinator implements RevocationGate {
  @FunctionalInterface
  public interface Access {
    void suspend(RevocationScope scope, Instant effectiveAt);
  }

  private final Clock clock;
  private final Access access;
  private final ConcurrentMap<DatasetId, Instant> effectiveInstants = new ConcurrentHashMap<>();

  public RevocationCoordinator(Clock clock) {
    this(clock, (scope, effectiveAt) -> {});
  }

  public RevocationCoordinator(Clock clock, Access access) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.access = Objects.requireNonNull(access, "access");
  }

  public void suspend(RevocationScope scope, Instant effectiveAt) {
    Instant earliest =
        effectiveInstants.merge(
            scope.datasetId(),
            effectiveAt,
            (previous, requested) -> requested.isBefore(previous) ? requested : previous);
    access.suspend(scope, earliest);
  }

  @Override
  public void requireActive(DatasetId datasetId) {
    Instant effectiveAt = effectiveInstants.get(datasetId);
    if (effectiveAt != null && !clock.instant().isBefore(effectiveAt)) {
      throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
    }
  }
}
