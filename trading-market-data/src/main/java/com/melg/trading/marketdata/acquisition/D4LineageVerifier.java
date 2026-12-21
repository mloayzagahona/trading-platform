package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import java.nio.file.Path;
import java.util.Objects;

/** Verifies D3 receipt/archive/revision lineage against a staged generation. */
public final class D4LineageVerifier {
  private final Path acquisitionRoot;
  private final RevocationGate revocations;

  public D4LineageVerifier(Path acquisitionRoot) {
    this(acquisitionRoot, RevocationGate.NONE);
  }

  public D4LineageVerifier(Path acquisitionRoot, RevocationGate revocations) {
    if (acquisitionRoot == null) {
      throw new IllegalArgumentException("acquisitionRoot must not be null");
    }
    this.acquisitionRoot = acquisitionRoot;
    this.revocations = Objects.requireNonNull(revocations, "revocations");
  }

  public PublicationEvidence.Lineage verify(AcquisitionPlan plan, StagedDataset staged) {
    if (plan == null || staged == null) {
      throw LineageFiles.invalid("lineage input is missing");
    }
    Runnable requireAccess = () -> revocations.requireReadable(staged.id());
    try {
      requireAccess.run();
      AcquisitionFiles.rejectSymlinks(acquisitionRoot);
      LineageFiles.StageReceipt receipt = LineageFiles.readReceipt(acquisitionRoot, plan.planId());
      if (!receipt.fingerprint().equals(plan.requestFingerprint())
          || !receipt.datasetId().equals(staged.id().value())
          || !receipt.digest().equals(staged.digest())) {
        throw LineageFiles.invalid(
            "collection receipt does not match the plan and staged generation");
      }
      String receiptDigest =
          LineageFiles.fileDigest(LineageFiles.receiptPath(acquisitionRoot, plan.planId()));
      if (receipt.direct()) {
        return DirectLineageVerifier.verify(
            acquisitionRoot, plan, staged, receipt, receiptDigest, requireAccess);
      }
      return RefreshLineageVerifier.verify(
          acquisitionRoot, plan, staged, receipt, receiptDigest, requireAccess);
    } catch (SnapshotException exception) {
      throw exception;
    } catch (Exception exception) {
      throw LineageFiles.invalid("acquisition lineage verification failed");
    }
  }
}
