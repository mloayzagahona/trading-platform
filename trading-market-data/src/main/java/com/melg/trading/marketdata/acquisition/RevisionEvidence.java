package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_CHECKPOINT_INVALID;
import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DatasetId;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Immutable identities and audit trail for a proposed overlap correction. */
public record RevisionEvidence(
    String refreshPlanId,
    String previousPlanId,
    String previousDatasetId,
    String newPlanId,
    String newDatasetId,
    String previousLogicalDigest,
    String newLogicalDigest,
    PlannedRange overlap,
    int changedKeyCount,
    String changedKeyDigest,
    ApprovalStatus approvalStatus,
    String reviewer,
    Instant decidedAt) {
  /** Approval state of a recorded overlap correction. */
  public enum ApprovalStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED
  }

  public RevisionEvidence {
    if (!AcquisitionFiles.safeComponent(refreshPlanId)
        || !AcquisitionFiles.safeComponent(previousPlanId)
        || !AcquisitionFiles.safeComponent(previousDatasetId)
        || !AcquisitionFiles.safeComponent(newPlanId)
        || !AcquisitionFiles.safeComponent(newDatasetId)
        || !AcquisitionFiles.isDigest(previousLogicalDigest)
        || !AcquisitionFiles.isDigest(newLogicalDigest)
        || !AcquisitionFiles.isDigest(changedKeyDigest)
        || overlap == null
        || changedKeyCount <= 0) throw invalid();
    if (approvalStatus == null) throw invalid();
    if (approvalStatus == ApprovalStatus.PENDING_REVIEW) {
      if (reviewer != null || decidedAt != null) throw invalid();
    } else if (reviewer == null || reviewer.isBlank() || decidedAt == null) {
      throw invalid();
    }
  }

  public static String refreshId(AcquisitionPlan next, DatasetId newId) {
    return "refresh-"
        + AcquisitionFiles.digest(JSON.writeValueAsBytes(List.of(next.planId(), newId.value())));
  }

  public static void write(Path acquisitionRoot, RevisionEvidence evidence) throws IOException {
    AcquisitionFiles.writeRecord(path(acquisitionRoot, evidence.refreshPlanId()), evidence);
  }

  public static Optional<RevisionEvidence> read(Path acquisitionRoot, String refreshPlanId)
      throws IOException {
    var evidence =
        AcquisitionFiles.readRecord(path(acquisitionRoot, refreshPlanId), RevisionEvidence.class);
    if (evidence.isPresent() && !refreshPlanId.equals(evidence.orElseThrow().refreshPlanId()))
      throw invalid();
    return evidence;
  }

  RevisionEvidence decide(String reviewer, Instant at, boolean approved) {
    return new RevisionEvidence(
        refreshPlanId,
        previousPlanId,
        previousDatasetId,
        newPlanId,
        newDatasetId,
        previousLogicalDigest,
        newLogicalDigest,
        overlap,
        changedKeyCount,
        changedKeyDigest,
        approved ? ApprovalStatus.APPROVED : ApprovalStatus.REJECTED,
        reviewer,
        at);
  }

  static AcquisitionException invalid() {
    return new AcquisitionException(MD_CHECKPOINT_INVALID, "Invalid refresh evidence or intent");
  }

  private static Path path(Path root, String refreshId) {
    if (!AcquisitionFiles.safeComponent(refreshId)) throw invalid();
    return root.resolve("revisions").resolve(refreshId + ".json");
  }
}
