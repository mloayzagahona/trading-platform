package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import com.melg.trading.marketdata.governance.PurgeInventory.Location;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/** Coordinates an explicit termination drill using host-owned inventory and removal. */
public final class DatasetPurgeCommand {
  @FunctionalInterface
  public interface InventorySource {
    PurgeInventory inspect(RevocationScope scope);
  }

  @FunctionalInterface
  public interface PurgeAction {
    void purge(Location location) throws IOException;
  }

  private final RevocationCoordinator revocations;
  private final InventorySource inventory;
  private final PurgeAction action;
  private final Clock clock;

  public DatasetPurgeCommand(
      RevocationCoordinator revocations,
      InventorySource inventory,
      PurgeAction action,
      Clock clock) {
    this.revocations = Objects.requireNonNull(revocations, "revocations");
    this.inventory = Objects.requireNonNull(inventory, "inventory");
    this.action = Objects.requireNonNull(action, "action");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  public PurgeEvidence terminate(AccessScope authorization, Instant effectiveAt) {
    if (authorization == null
        || effectiveAt == null
        || authorization.datasetId() == null
        || authorization.datasetId().isBlank()
        || effectiveAt.isAfter(clock.instant())) {
      throw new DataAccessDeniedException(Reason.INVALID_REQUEST);
    }
    RevocationScope scope = new RevocationScope(new DatasetId(authorization.datasetId()));
    revocations.suspend(authorization, effectiveAt);
    revocations.requireDurablyEffective(scope.datasetId());
    PurgeInventory copies;
    try {
      copies = Objects.requireNonNull(inventory.inspect(scope));
    } catch (RuntimeException exception) {
      throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
    }
    var results = copies.locations().stream().map(this::purge).toList();
    return new PurgeEvidence(scope.datasetId(), clock.instant(), results);
  }

  private LocationResult purge(Location location) {
    if (!location.remainingAuthorizedReferences().isEmpty()) {
      return new LocationResult(
          location.locationId(), location.kind(), Outcome.BINDING_EXCEPTION, null);
    }
    try {
      action.purge(location);
      return new LocationResult(location.locationId(), location.kind(), Outcome.REMOVED, null);
    } catch (IOException | RuntimeException exception) {
      return new LocationResult(
          location.locationId(), location.kind(), Outcome.FAILED, PurgeEvidence.ACTION_FAILED);
    }
  }
}
