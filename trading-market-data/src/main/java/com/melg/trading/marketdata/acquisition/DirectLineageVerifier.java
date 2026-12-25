package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Verifies direct-collection receipts, artifact digests, and replayed archived pages. */
final class DirectLineageVerifier {
  private DirectLineageVerifier() {}

  static PublicationEvidence.Lineage verify(
      Path acquisitionRoot,
      AcquisitionPlan plan,
      StagedDataset staged,
      LineageFiles.StageReceipt receipt,
      String receiptDigest,
      Runnable requireAccess)
      throws IOException {
    requireAccess.run();
    verifyArtifactDigest(acquisitionRoot, plan, staged);
    Checkpoint checkpoint = LineageCheckpoints.requireCheckpoint(acquisitionRoot, plan.planId());
    LineageCheckpoints.verifyShape(checkpoint, plan);
    requireAccess.run();
    Map<String, MinuteBar> replayed = verifyDirectPages(acquisitionRoot, plan, requireAccess);
    requireAccess.run();
    verifyReplayedDigest(acquisitionRoot, plan, staged, replayed);
    String manifestDigest = LineageCheckpoints.digest(checkpoint);
    return new PublicationEvidence.Lineage(
        PublicationEvidence.LineageKind.DIRECT,
        plan.planId(),
        plan.requestFingerprint(),
        manifestDigest,
        plan.planId(),
        receiptDigest,
        staged.id().value(),
        staged.digest(),
        null,
        null,
        null,
        null,
        null,
        "DIRECT");
  }

  private static void verifyArtifactDigest(
      Path acquisitionRoot, AcquisitionPlan plan, StagedDataset staged) throws IOException {
    Path artifact =
        acquisitionRoot.resolve("artifacts").resolve(plan.planId()).resolve(staged.id().value());
    var metadata = AcquisitionRunner.metadata(plan, acquisitionRoot, staged.id());
    List<MinuteBar> rows;
    try (var stream = CanonicalM1.open(artifact, metadata)) {
      rows = stream.toList();
    }
    CoverageAssessment coverage = MinuteCoverage.assess(metadata, rows.stream());
    String digest = CanonicalM1.logicalDigest(rows, coverage, CanonicalM1.metadataDigest(metadata));
    if (!digest.equals(staged.digest())) {
      throw LineageFiles.invalid("canonical artifact does not match the staged logical digest");
    }
  }

  private static Map<String, MinuteBar> verifyDirectPages(
      Path acquisitionRoot, AcquisitionPlan plan, Runnable requireAccess) throws IOException {
    RawPageArchive archive = new RawPageArchive(acquisitionRoot);
    AcquisitionCheckpoint checkpoints = new AcquisitionCheckpoint(acquisitionRoot);
    RangeFetchLoop replay =
        new RangeFetchLoop(
            null,
            archive,
            checkpoints,
            plan,
            plan.windowEnd(),
            Clock.fixed(plan.asOf(), ZoneOffset.UTC),
            null,
            requireAccess);
    return replay.replayComplete();
  }

  private static void verifyReplayedDigest(
      Path acquisitionRoot,
      AcquisitionPlan plan,
      StagedDataset staged,
      Map<String, MinuteBar> replayed)
      throws IOException {
    var metadata = AcquisitionRunner.metadata(plan, acquisitionRoot, staged.id());
    Map<String, MinuteBar> merged =
        DatabentoGapFill.applyPersisted(plan, metadata, replayed, acquisitionRoot);
    List<MinuteBar> rows =
        new ArrayList<>(merged.values())
            .stream()
                .sorted(
                    Comparator.comparing(MinuteBar::contractId).thenComparing(MinuteBar::barStart))
                .toList();
    CoverageAssessment coverage = MinuteCoverage.assess(metadata, rows.stream());
    String digest = CanonicalM1.logicalDigest(rows, coverage, CanonicalM1.metadataDigest(metadata));
    if (!digest.equals(staged.digest())) {
      throw LineageFiles.invalid("archived pages do not match the staged logical digest");
    }
  }
}
