package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.function.Function;

/** Trusted internal inputs supplied by the host composition to D4 adapters. */
public record SnapshotComposition(
    Function<DatasetId, AccessScope> datasetScopes,
    Function<String, AccessScope> profileScopes,
    DataAccessGate gate,
    Function<DatasetId, AcquisitionPlan> trustedPlans,
    Path acquisitionRoot,
    Clock clock) {
  public SnapshotComposition {
    Objects.requireNonNull(datasetScopes, "datasetScopes");
    Objects.requireNonNull(profileScopes, "profileScopes");
    Objects.requireNonNull(gate, "gate");
    Objects.requireNonNull(trustedPlans, "trustedPlans");
    Objects.requireNonNull(acquisitionRoot, "acquisitionRoot");
    Objects.requireNonNull(clock, "clock");
  }

  /** Fails closed until a host supplies trusted scopes, plans, and lineage root. */
  public static SnapshotComposition failClosed() {
    return new SnapshotComposition(
        id -> null,
        profileId -> null,
        (scope, now) -> {
          throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
        },
        id -> null,
        Path.of(""),
        Clock.systemUTC());
  }
}
