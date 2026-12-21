package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import java.time.Instant;
import java.util.Objects;

/** Requires rights for the requested operation and proof of purge before real-data use. */
public final class RealDataReadiness {
  private final DataAccessGate gate;

  public RealDataReadiness(DataAccessGate gate) {
    this.gate = Objects.requireNonNull(gate, "gate");
  }

  public void require(AccessScope scope, PurgeEvidence evidence, Instant now) {
    if (scope == null || now == null) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    gate.require(scope, now);
    if (evidence == null
        || !evidence.datasetId().value().equals(scope.datasetId())
        || evidence.recordedAt().isAfter(now)
        || !evidence.complete()) {
      throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
    }
  }
}
