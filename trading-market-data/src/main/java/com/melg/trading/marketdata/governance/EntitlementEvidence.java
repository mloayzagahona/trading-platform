package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import java.time.Instant;
import java.util.Set;

/** Verified metadata from an entitlement authority, independent of the licensed data itself. */
public record EntitlementEvidence(
    String approvalReference,
    String account,
    String source,
    Set<Operation> operations,
    Set<String> datasetIds,
    PlannedRange plannedRange,
    Instant validFrom,
    Instant expiresAt,
    boolean retentionControlsVerified) {
  public EntitlementEvidence {
    operations = Set.copyOf(operations);
    datasetIds = Set.copyOf(datasetIds);
  }

  boolean covers(AccessScope scope, Instant now) {
    if (!retentionControlsVerified
        || approvalReference == null
        || approvalReference.isBlank()
        || !scope.account().equals(account)
        || !scope.source().equals(source)
        || !operations.contains(scope.operation())
        || validFrom == null
        || expiresAt == null
        || now.isBefore(validFrom)
        || !now.isBefore(expiresAt)) {
      return false;
    }
    if (scope.datasetId() != null) {
      return datasetIds.contains(scope.datasetId());
    }
    return plannedRange != null
        && !scope.plannedRange().startInclusive().isBefore(plannedRange.startInclusive())
        && !scope.plannedRange().endExclusive().isAfter(plannedRange.endExclusive());
  }
}
