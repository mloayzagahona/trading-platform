package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeMap;

/** Checkpoint loading, shape checks, and manifest digest construction. */
final class LineageCheckpoints {
  private LineageCheckpoints() {}

  static Checkpoint requireCheckpoint(Path acquisitionRoot, String planId) throws IOException {
    return new AcquisitionCheckpoint(acquisitionRoot)
        .load(planId)
        .orElseThrow(() -> LineageFiles.invalid("durable checkpoint is missing"));
  }

  static void verifyShape(Checkpoint checkpoint, AcquisitionPlan plan) {
    if (!checkpoint.planId().equals(plan.planId())
        || !checkpoint.requestFingerprint().equals(plan.requestFingerprint())
        || !checkpoint.frozenRange().equals(plan.actualCoverage())
        || !checkpoint.candidateContractIds().equals(sortedCandidateIds(plan))
        || checkpoint.ranges().isEmpty()) {
      throw LineageFiles.invalid("durable checkpoint does not match the frozen plan");
    }
    for (RangeProgress range : checkpoint.ranges().values()) {
      if (range.status() != RangeStatus.COMPLETE || range.nextPageOrdinal() <= 0) {
        throw LineageFiles.invalid("durable checkpoint range is incomplete");
      }
    }
  }

  static List<String> sortedCandidateIds(AcquisitionPlan plan) {
    return plan.candidates().stream().map(ContractCandidate::contractId).sorted().toList();
  }

  static String digest(Checkpoint checkpoint) {
    StringBuilder sb = new StringBuilder("d4-archive/v1\n");
    sb.append(checkpoint.planId()).append('\n').append(checkpoint.requestFingerprint());
    new TreeMap<>(checkpoint.ranges())
        .forEach((id, range) ->
            sb.append('\n')
                .append(id)
                .append('|')
                .append(range.nextPageOrdinal())
                .append('|')
                .append(range.requeryEpoch())
                .append('|')
                .append(range.lastDurablePageDigest()));
    return AcquisitionFiles.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
  }
}
