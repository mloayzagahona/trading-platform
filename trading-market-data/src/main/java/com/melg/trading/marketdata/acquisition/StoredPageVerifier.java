package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Verifies archived page provenance for durable collection checkpoints. */
final class StoredPageVerifier {
  private StoredPageVerifier() {}

  static String verify(
      Path acquisitionRoot, String fingerprint, String planId, Checkpoint checkpoint)
      throws IOException {
    if (checkpoint.ranges().isEmpty()) {
      throw LineageFiles.invalid("durable checkpoint has no ranges");
    }
    RawPageArchive archive = new RawPageArchive(acquisitionRoot);
    StringBuilder manifest = new StringBuilder();
    manifest.append("d4-archive/v1\n").append(planId).append('\n').append(fingerprint);
    List<Map.Entry<String, RangeProgress>> ranges =
        checkpoint.ranges().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
    for (Map.Entry<String, RangeProgress> entry : ranges) {
      RangeProgress range = entry.getValue();
      if (range.status() != RangeStatus.COMPLETE || range.nextPageOrdinal() <= 0) {
        throw LineageFiles.invalid("durable checkpoint range is incomplete");
      }
      String lastDigest = null;
      for (int ordinal = 0; ordinal < range.nextPageOrdinal(); ordinal++) {
        String pageId =
            entry.getKey()
                + (range.requeryEpoch() == 0 ? "" : "-q" + range.requeryEpoch())
                + "-"
                + ordinal;
        RawPageArchive.Provenance provenance =
            archive
                .provenance(fingerprint, pageId)
                .orElseThrow(() -> LineageFiles.invalid("missing durable page provenance"));
        if (!provenance.planId().equals(planId)
            || !provenance.requestFingerprint().equals(fingerprint)
            || !provenance.pageId().equals(pageId)
            || provenance.requestIdentity() == null
            || provenance.requestIdentity().isBlank()) {
          throw LineageFiles.invalid("durable page provenance does not match checkpoint");
        }
        archive.loadVerified(provenance.responseDigest());
        lastDigest = provenance.responseDigest();
        manifest.append('\n').append(pageId).append('|').append(lastDigest);
      }
      if (!Objects.equals(lastDigest, range.lastDurablePageDigest())) {
        throw LineageFiles.invalid("durable checkpoint does not match archived page digests");
      }
    }
    return AcquisitionFiles.digest(manifest.toString().getBytes(StandardCharsets.UTF_8));
  }

  static void verifyPrevious(
      Path acquisitionRoot,
      RefreshCollection.Intent intent,
      RefreshCollection.StageReceipt previous)
      throws IOException {
    if (previous.direct()) {
      Checkpoint previousCheckpoint =
          LineageCheckpoints.requireCheckpoint(acquisitionRoot, intent.previousPlanId());
      if (!previousCheckpoint.requestFingerprint().equals(previous.fingerprint())) {
        throw LineageFiles.invalid("previous checkpoint does not match refresh intent");
      }
      StoredPageVerifier.verify(
          acquisitionRoot, previous.fingerprint(), intent.previousPlanId(), previousCheckpoint);
    } else {
      String previousRefreshId =
          "refresh-"
              + AcquisitionFiles.digest(
                  JSON.writeValueAsBytes(List.of(intent.previousPlanId(), previous.datasetId())));
      Checkpoint previousRefreshCheckpoint =
          LineageCheckpoints.requireCheckpoint(acquisitionRoot, previousRefreshId);
      StoredPageVerifier.verify(
          acquisitionRoot,
          previousRefreshCheckpoint.requestFingerprint(),
          previousRefreshId,
          previousRefreshCheckpoint);
    }
  }
}
