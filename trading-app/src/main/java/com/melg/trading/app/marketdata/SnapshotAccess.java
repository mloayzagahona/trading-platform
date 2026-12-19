package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import java.time.Clock;
import java.util.Objects;
import java.util.function.Function;

/** Resolves trusted D4 access scopes and applies the D1 gate before protected access. */
public final class SnapshotAccess {
  private final Function<DatasetId, AccessScope> trustedScopes;
  private final Function<String, AccessScope> trustedProfiles;
  private final DataAccessGate gate;
  private final Clock clock;

  public SnapshotAccess(
      Function<DatasetId, AccessScope> trustedScopes, DataAccessGate gate, Clock clock) {
    this(trustedScopes, profileId -> null, gate, clock);
  }

  public SnapshotAccess(
      Function<DatasetId, AccessScope> trustedScopes,
      Function<String, AccessScope> trustedProfiles,
      DataAccessGate gate,
      Clock clock) {
    this.trustedScopes = Objects.requireNonNull(trustedScopes, "trustedScopes");
    this.trustedProfiles = Objects.requireNonNull(trustedProfiles, "trustedProfiles");
    this.gate = Objects.requireNonNull(gate, "gate");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  public AccessScope requireProfile(String profileId) {
    if (profileId == null || profileId.isBlank()) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    AccessScope resolved;
    try {
      resolved = trustedProfiles.apply(profileId);
    } catch (RuntimeException exception) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
    if (resolved == null
        || !profileId.equals(resolved.inputReference())
        || resolved.source() == null
        || resolved.source().isBlank()
        || resolved.account() == null
        || resolved.account().isBlank()
        || resolved.plannedRange() == null
        || resolved.datasetId() != null) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    AccessScope derived =
        new AccessScope(
            AccessScope.Operation.REPLAY,
            profileId,
            resolved.source(),
            resolved.account(),
            null,
            resolved.plannedRange());
    gate.require(derived, clock.instant());
    return derived;
  }

  public AccessScope requireDataset(AccessScope.Operation operation, DatasetId id) {
    if (operation == null || id == null || id.value() == null || id.value().isBlank()) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    AccessScope resolved;
    try {
      resolved = trustedScopes.apply(id);
    } catch (RuntimeException exception) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
    if (resolved == null
        || resolved.datasetId() == null
        || !resolved.datasetId().equals(id.value())) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    AccessScope derived =
        new AccessScope(
            operation,
            resolved.inputReference(),
            resolved.source(),
            resolved.account(),
            resolved.datasetId(),
            resolved.plannedRange());
    gate.require(derived, clock.instant());
    return derived;
  }
}
