package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Ordered causal roll decision, including explicit attested unavailability. */
public record RollDecision(
    String root,
    String priorContractId,
    String selectedContractId,
    Instant decisionTime,
    Instant effectiveTime,
    Long priorVolume,
    Long selectedVolume,
    String reason,
    List<String> evidenceReferences,
    String policyDigest) {
  public RollDecision {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(decisionTime, "decisionTime");
    Objects.requireNonNull(effectiveTime, "effectiveTime");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(policyDigest, "policyDigest");
    evidenceReferences =
        List.copyOf(Objects.requireNonNull(evidenceReferences, "evidenceReferences"));
  }

  public boolean unavailable() {
    return selectedContractId == null;
  }

  public String reference() {
    return root
        + "@"
        + effectiveTime
        + "@"
        + (selectedContractId == null ? "UNAVAILABLE" : selectedContractId);
  }
}
