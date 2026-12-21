package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Verifies refresh lineage against the previous collection and approved revision. */
final class RefreshLineageVerifier {
  private RefreshLineageVerifier() {}

  static PublicationEvidence.Lineage verify(
      Path acquisitionRoot,
      AcquisitionPlan plan,
      StagedDataset staged,
      LineageFiles.StageReceipt receipt,
      String receiptDigest,
      Runnable requireAccess)
      throws IOException {
    requireAccess.run();
    String refreshId = RevisionEvidence.refreshId(plan, staged.id());
    Optional<RefreshCollection.Intent> intentOptional =
        AcquisitionFiles.readRecord(
            acquisitionRoot.resolve("refresh-intents").resolve(refreshId + ".json"),
            RefreshCollection.Intent.class);
    if (intentOptional.isEmpty()) {
      throw LineageFiles.invalid("refresh intent is missing");
    }
    RefreshCollection.Intent intent = intentOptional.get();
    if (!intent.nextFingerprint().equals(plan.requestFingerprint())) {
      throw LineageFiles.invalid("refresh intent does not match the frozen plan");
    }
    RefreshCollection.StageReceipt previous = intent.previous();
    LineageFiles.StageReceipt previousReceipt =
        LineageFiles.readReceipt(acquisitionRoot, intent.previousPlanId());
    if (!previousReceipt.fingerprint().equals(previous.fingerprint())
        || !previousReceipt.datasetId().equals(previous.datasetId())
        || !previousReceipt.digest().equals(previous.digest())
        || previousReceipt.direct() != previous.direct()) {
      throw LineageFiles.invalid("previous collection receipt does not match refresh intent");
    }
    requireAccess.run();
    StoredPageVerifier.verifyPrevious(acquisitionRoot, intent, previous);
    String previousReceiptDigest =
        LineageFiles.fileDigest(LineageFiles.receiptPath(acquisitionRoot, intent.previousPlanId()));
    requireAccess.run();
    Revision revision = resolveRevision(acquisitionRoot, refreshId, intent, plan, staged, receipt);
    RefreshCollection.Intent fingerprintIntent =
        intent.unchangedDigest() == null
            ? intent
            : new RefreshCollection.Intent(
                intent.previousPlanId(),
                intent.previous(),
                intent.nextFingerprint(),
                intent.overlap(),
                null);
    String refreshFingerprint =
        AcquisitionFiles.digest(JSON.writeValueAsBytes(List.of(refreshId, fingerprintIntent)));
    Checkpoint refreshCheckpoint = LineageCheckpoints.requireCheckpoint(acquisitionRoot, refreshId);
    if (!refreshCheckpoint.requestFingerprint().equals(refreshFingerprint)
        || !refreshCheckpoint.frozenRange().equals(plan.actualCoverage())
        || !refreshCheckpoint
            .candidateContractIds()
            .equals(LineageCheckpoints.sortedCandidateIds(plan))) {
      throw LineageFiles.invalid("refresh fetch checkpoint does not match the frozen plan");
    }
    requireAccess.run();
    String manifestDigest =
        RefreshPageVerifier.verify(
            acquisitionRoot, plan, refreshFingerprint, refreshId, refreshCheckpoint);
    requireAccess.run();
    return new PublicationEvidence.Lineage(
        PublicationEvidence.LineageKind.REFRESH,
        plan.planId(),
        plan.requestFingerprint(),
        manifestDigest,
        plan.planId(),
        receiptDigest,
        staged.id().value(),
        staged.digest(),
        intent.previousPlanId(),
        previous.datasetId(),
        previous.digest(),
        revision.id(),
        revision.digest(),
        revision.status());
  }

  private static Revision resolveRevision(
      Path acquisitionRoot,
      String refreshId,
      RefreshCollection.Intent intent,
      AcquisitionPlan plan,
      StagedDataset staged,
      LineageFiles.StageReceipt receipt)
      throws IOException {
    if (intent.unchangedDigest() != null) {
      if (!intent.unchangedDigest().equals(staged.digest())
          || !intent.unchangedDigest().equals(receipt.digest())
          || RevisionEvidence.read(acquisitionRoot, refreshId).isPresent()) {
        throw LineageFiles.invalid("unchanged refresh lineage does not match");
      }
      return new Revision("UNCHANGED", refreshId, null);
    }
    RevisionEvidence revision =
        RevisionEvidence.read(acquisitionRoot, refreshId)
            .orElseThrow(() -> LineageFiles.invalid("approved refresh revision is missing"));
    if (revision.approvalStatus() != RevisionEvidence.ApprovalStatus.APPROVED
        || !revision.refreshPlanId().equals(refreshId)
        || !revision.previousPlanId().equals(intent.previousPlanId())
        || !revision.previousDatasetId().equals(intent.previous().datasetId())
        || !revision.previousLogicalDigest().equals(intent.previous().digest())
        || !revision.newPlanId().equals(plan.planId())
        || !revision.newDatasetId().equals(staged.id().value())
        || !revision.newLogicalDigest().equals(staged.digest())
        || !revision.newLogicalDigest().equals(receipt.digest())) {
      throw LineageFiles.invalid("refresh revision is not approved for this generation");
    }
    return new Revision(
        "APPROVED",
        refreshId,
        LineageFiles.fileDigest(acquisitionRoot.resolve("revisions").resolve(refreshId + ".json")));
  }

  private record Revision(String status, String id, String digest) {}
}
