package com.melg.trading.core.strategy;

import java.util.List;
import java.util.Objects;

/** Complete result of evaluating one strategy profile at one watermark. */
public record StrategyOutcome(
    List<StrategyDecision> decisions,
    List<TradeIntent> intents,
    List<ProtectiveRequest> protectiveRequests,
    List<StrategyEvidenceObservation> evidence,
    List<TargetModification> targetModifications) {
  public StrategyOutcome {
    Objects.requireNonNull(decisions, "decisions");
    Objects.requireNonNull(intents, "intents");
    Objects.requireNonNull(protectiveRequests, "protectiveRequests");
    Objects.requireNonNull(evidence, "evidence");
    Objects.requireNonNull(targetModifications, "targetModifications");
    decisions = List.copyOf(decisions);
    intents = List.copyOf(intents);
    protectiveRequests = List.copyOf(protectiveRequests);
    evidence = List.copyOf(evidence);
    targetModifications = List.copyOf(targetModifications);
  }

  /** Compatibility constructor for producers without a target modification request. */
  public StrategyOutcome(
      List<StrategyDecision> decisions,
      List<TradeIntent> intents,
      List<ProtectiveRequest> protectiveRequests,
      List<StrategyEvidenceObservation> evidence) {
    this(decisions, intents, protectiveRequests, evidence, List.of());
  }

  public static StrategyOutcome empty() {
    return new StrategyOutcome(List.of(), List.of(), List.of(), List.of(), List.of());
  }
}
