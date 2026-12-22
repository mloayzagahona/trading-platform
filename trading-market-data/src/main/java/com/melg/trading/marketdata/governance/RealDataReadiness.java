package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import java.time.Instant;
import java.util.Objects;

/** Requires rights for the requested operation and proof of purge before real-data use. */
public final class RealDataReadiness {
  private final LicensedAccessGate gate;

  public RealDataReadiness(LicensedAccessGate gate) {
    this.gate = Objects.requireNonNull(gate, "gate");
  }

  public void require(AccessScope scope, PurgeEvidence evidence, Instant now) {
    if (scope == null || now == null) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    gate.requireLicensed(scope, now);
    requirePurge(scope.datasetId(), evidence, now);
  }

  public static void requirePurge(String datasetId, PurgeEvidence evidence, Instant now) {
    if (evidence == null
        || !evidence.datasetId().value().equals(datasetId)
        || evidence.recordedAt().isAfter(now)
        || !evidence.complete()) {
      throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
    }
  }
}
