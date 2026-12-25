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

/**
 * Enforces origin authenticity and dataset revocation only: per the maintainer ruling of
 * 2026-12-24, possession of a valid vendor API key is the authority, and the entitlement-evidence
 * coverage ceremony was retired the same day.
 */
public final class OriginRevocationGate implements DataAccessGate, LicensedAccessGate {
  private final InputOriginVerifier origins;
  private final RevocationGate revocations;

  public OriginRevocationGate(InputOriginVerifier origins, RevocationGate revocations) {
    this.origins = Objects.requireNonNull(origins, "origins");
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
  }

  @Override
  public void requireLicensed(AccessScope scope, Instant now) {
    Origin origin = requireOrigin(scope, now);
    if (origin != Origin.LICENSED) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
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

  private Origin verifiedOrigin(AccessScope scope) {
    try {
      return origins.verify(scope);
    } catch (RuntimeException exception) {
      throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
    }
  }

  private static boolean hasValue(String value) {
    return value != null && !value.isBlank();
  }
}
