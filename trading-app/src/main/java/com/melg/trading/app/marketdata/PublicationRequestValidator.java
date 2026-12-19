package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Authorizes and validates publication inputs before any database transaction. */
final class PublicationRequestValidator {
  private PublicationRequestValidator() {}

  record Validated(AccessScope scope, PublicationEvidence.Rights rights) {}

  static Validated validate(
      String profileId,
      StagedDataset staged,
      PublicationEvidence evidence,
      SnapshotAccess access,
      DatabaseReadiness readiness,
      Function<DatasetId, AcquisitionPlan> trustedPlans,
      D4LineageVerifier lineageVerifier,
      Function<String, Optional<PublicationEvidence.Rights>> rightsLookup,
      Clock clock) {
    if (profileId == null || profileId.isBlank()) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    if (staged == null || evidence == null) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "publication input is missing");
    }
    AccessScope scope;
    try {
      scope = access.requireDataset(AccessScope.Operation.STORE, staged.id());
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "STORE entitlement denied");
    }
    try {
      readiness.verify();
    } catch (MarketDataInputException exception) {
      throw new SnapshotException(
          PublisherErrors.dbCategory(exception), "database readiness check failed");
    } catch (RuntimeException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database readiness check failed");
    }
    AcquisitionPlan plan;
    try {
      plan = trustedPlans.apply(staged.id());
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "trusted acquisition plan unavailable");
    }
    if (plan == null) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "trusted acquisition plan missing");
    }
    PublicationEvidence.Lineage verifiedLineage;
    try {
      verifiedLineage = lineageVerifier.verify(plan, staged);
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "acquisition lineage invalid");
    }
    if (!Objects.equals(evidence.lineage(), verifiedLineage)) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "lineage evidence mismatch");
    }
    PublicationEvidence.Rights rights;
    try {
      Optional<PublicationEvidence.Rights> found = rightsLookup.apply(evidence.rightsReference());
      if (found == null || found.isEmpty()) {
        throw new SnapshotException("MD_SNAPSHOT_INVALID", "rights evidence missing");
      }
      rights = found.get();
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "rights evidence unavailable");
    }
    var now = clock.instant();
    if (!rights.reference().equals(evidence.rightsReference())
        || rights.source().isBlank()
        || rights.account().isBlank()
        || now.isBefore(rights.validFrom())
        || !now.isBefore(rights.validUntil())
        || !rights.source().equals(scope.source())
        || !rights.account().equals(scope.account())) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "rights evidence invalid");
    }
    return new Validated(scope, rights);
  }
}
