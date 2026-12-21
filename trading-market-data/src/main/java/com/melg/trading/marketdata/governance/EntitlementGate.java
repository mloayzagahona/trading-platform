package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.time.Instant;
import java.util.Objects;

/** Authorizes exactly one scope without calling a protected collaborator. */
public final class EntitlementGate implements DataAccessGate, LicensedAccessGate {
  private final InputOriginVerifier origins;
  private final EntitlementLookup evidence;
  private final RevocationGate revocations;

  public EntitlementGate(InputOriginVerifier origins, EntitlementLookup evidence) {
    this(origins, evidence, RevocationGate.NONE);
  }

  public EntitlementGate(
      InputOriginVerifier origins, EntitlementLookup evidence, RevocationGate revocations) {
    this.origins = Objects.requireNonNull(origins, "origins");
    this.evidence = Objects.requireNonNull(evidence, "evidence");
    this.revocations = Objects.requireNonNull(revocations, "revocations");
  }

  @Override
  public void require(AccessScope scope, Instant now) {
    Origin origin = requireOrigin(scope, now);
    if (origin == Origin.SYNTHETIC) {
      return;
    }
    if (origin != Origin.LICENSED) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
    requireCovered(scope, now);
  }

  @Override
  public void requireLicensed(AccessScope scope, Instant now) {
    Origin origin = requireOrigin(scope, now);
    if (origin != Origin.LICENSED) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
    requireCovered(scope, now);
  }

  private Origin requireOrigin(AccessScope scope, Instant now) {
    if (scope == null
        || now == null
        || scope.operation() == null
        || !hasValue(scope.source())
        || !hasValue(scope.inputReference())
        || (scope.datasetId() != null && scope.datasetId().isBlank())
        || (scope.datasetId() == null) == (scope.plannedRange() == null)) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    if (scope.datasetId() != null && revocations != RevocationGate.NONE) {
      revocations.requireActive(new DatasetId(scope.datasetId()));
    }
    return verifiedOrigin(scope);
  }

  private void requireCovered(AccessScope scope, Instant now) {
    if (!hasValue(scope.account()) || !covered(scope, now)) {
      throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
    }
  }

  private Origin verifiedOrigin(AccessScope scope) {
    try {
      return origins.verify(scope);
    } catch (RuntimeException exception) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
  }

  private boolean covered(AccessScope scope, Instant now) {
    try {
      return evidence.find(scope, now).filter(approval -> approval.covers(scope, now)).isPresent();
    } catch (RuntimeException exception) {
      // Evidence lookup failures are denials, not a channel for raw evidence or secrets.
      return false;
    }
  }

  private static boolean hasValue(String value) {
    return value != null && !value.isBlank();
  }
}
