package com.melg.trading.core.strategy;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Complete observable result of one strategy evaluation wave at a watermark. */
public record StrategyEvaluationBatch(
    Instant watermark,
    List<ProfileEvaluation> evaluations,
    ArbitrationResult arbitration,
    List<ProtectiveRequest> protectiveRequests) {
  public StrategyEvaluationBatch {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(evaluations, "evaluations");
    Objects.requireNonNull(arbitration, "arbitration");
    Objects.requireNonNull(protectiveRequests, "protectiveRequests");
    evaluations = List.copyOf(evaluations);
    protectiveRequests = List.copyOf(protectiveRequests);
  }
}
