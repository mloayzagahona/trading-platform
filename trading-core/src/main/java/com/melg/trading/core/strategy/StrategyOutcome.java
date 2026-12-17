package com.melg.trading.core.strategy;

import java.util.List;
import java.util.Objects;

/** Complete result of evaluating one strategy profile at one watermark. */
public record StrategyOutcome(
    List<StrategyDecision> decisions,
    List<TradeIntent> intents,
    List<ProtectiveRequest> protectiveRequests,
    List<StrategyEvidenceObservation> evidence) {
  public StrategyOutcome {
    Objects.requireNonNull(decisions, "decisions");
    Objects.requireNonNull(intents, "intents");
    Objects.requireNonNull(protectiveRequests, "protectiveRequests");
    Objects.requireNonNull(evidence, "evidence");
    decisions = List.copyOf(decisions);
    intents = List.copyOf(intents);
    protectiveRequests = List.copyOf(protectiveRequests);
    evidence = List.copyOf(evidence);
  }

  public static StrategyOutcome empty() {
    return new StrategyOutcome(List.of(), List.of(), List.of(), List.of());
  }
}
