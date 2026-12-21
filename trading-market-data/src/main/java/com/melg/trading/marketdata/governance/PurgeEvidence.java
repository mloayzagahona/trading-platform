package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.governance.PurgeInventory.Kind;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

public record PurgeEvidence(
    DatasetId datasetId, Instant recordedAt, List<LocationResult> locations) {
  public static final String ACTION_FAILED = "PURGE_ACTION_FAILED";

  public PurgeEvidence {
    Objects.requireNonNull(datasetId, "datasetId");
    Objects.requireNonNull(recordedAt, "recordedAt");
    locations = List.copyOf(locations);
  }

  public enum Outcome {
    REMOVED,
    BINDING_EXCEPTION,
    FAILED
  }

  public record LocationResult(
      String locationId, Kind kind, Outcome outcome, String failureCategory) {
    public LocationResult {
      PurgeInventory.requireSafeId(locationId);
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(outcome, "outcome");
      if (outcome == Outcome.FAILED
          ? !ACTION_FAILED.equals(failureCategory)
          : failureCategory != null) {
        throw new IllegalArgumentException("invalid purge outcome category");
      }
    }
  }

  public boolean complete() {
    if (locations.isEmpty()) {
      return false;
    }
    EnumSet<Kind> covered = EnumSet.noneOf(Kind.class);
    for (LocationResult row : locations) {
      if (row.outcome() != Outcome.REMOVED) {
        return false;
      }
      covered.add(row.kind());
    }
    return covered.equals(EnumSet.allOf(Kind.class));
  }

  public boolean recoverableCopyRemains() {
    return !complete();
  }

  @Override
  public String toString() {
    return "PurgeEvidence[recordedAt=" + recordedAt + ", locations=" + locations + "]";
  }
}
