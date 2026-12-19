package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.SnapshotException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Safe file access and receipt loading for lineage verification. */
final class LineageFiles {
  private LineageFiles() {}

  record StageReceipt(String fingerprint, String datasetId, String digest, boolean direct) {}

  static Path receiptPath(Path acquisitionRoot, String planId) {
    if (!AcquisitionFiles.safeComponent(planId)) {
      throw invalid("unsafe collection identity");
    }
    return acquisitionRoot.resolve("collections").resolve(planId + ".json");
  }

  static StageReceipt readReceipt(Path acquisitionRoot, String planId) throws IOException {
    RefreshCollection.StageReceipt receipt =
        AcquisitionFiles.readRecord(
                receiptPath(acquisitionRoot, planId), RefreshCollection.StageReceipt.class)
            .orElseThrow(() -> invalid("collection receipt is missing"));
    return new StageReceipt(
        receipt.fingerprint(), receipt.datasetId(), receipt.digest(), receipt.direct());
  }

  static String fileDigest(Path path) throws IOException {
    AcquisitionFiles.rejectSymlinks(path);
    if (!Files.isRegularFile(path)) {
      throw invalid("lineage file is missing");
    }
    return AcquisitionFiles.digest(AcquisitionFiles.read(path));
  }

  static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_SNAPSHOT_INVALID", reason);
  }
}
