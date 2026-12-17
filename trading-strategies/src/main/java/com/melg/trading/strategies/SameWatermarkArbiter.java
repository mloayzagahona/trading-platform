package com.melg.trading.strategies;

import com.melg.trading.core.strategy.ArbitrationCandidate;
import com.melg.trading.core.strategy.ArbitrationDecision;
import com.melg.trading.core.strategy.ArbitrationRequest;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.StrategyArbiter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Deterministic same-watermark entry arbitration. Protective requests are never candidates. */
public final class SameWatermarkArbiter implements StrategyArbiter {
  @Override
  public ArbitrationResult arbitrate(ArbitrationRequest request) {
    Objects.requireNonNull(request, "request");
    var byContract = new LinkedHashMap<String, List<ArbitrationCandidate>>();
    for (ArbitrationCandidate candidate : request.candidates()) {
      byContract
          .computeIfAbsent(candidate.intent().contractId(), ignored -> new ArrayList<>())
          .add(candidate);
    }

    var decisions = new ArrayList<ArbitrationDecision>();
    for (Map.Entry<String, List<ArbitrationCandidate>> entry : byContract.entrySet()) {
      String contract = entry.getKey();
      List<ArbitrationCandidate> group = entry.getValue();
      if (request.exposedContracts().contains(contract)) {
        for (ArbitrationCandidate candidate : group) {
          decisions.add(
              new ArbitrationDecision(
                  candidate.intent().intentId(),
                  candidate.profileId(),
                  ArbitrationStatus.REJECTED_EXPOSURE,
                  "contract has existing pending or open exposure: " + contract));
        }
        continue;
      }
      boolean hasLong =
          group.stream()
              .anyMatch(
                  c -> c.intent().direction() == com.melg.trading.core.strategy.Direction.LONG);
      boolean hasShort =
          group.stream()
              .anyMatch(
                  c -> c.intent().direction() == com.melg.trading.core.strategy.Direction.SHORT);
      if (hasLong && hasShort) {
        for (ArbitrationCandidate candidate : group) {
          decisions.add(
              new ArbitrationDecision(
                  candidate.intent().intentId(),
                  candidate.profileId(),
                  ArbitrationStatus.REJECTED_OPPOSING_BATCH,
                  "opposing eligible entries rejected as a batch for " + contract));
        }
        continue;
      }
      List<ArbitrationCandidate> ordered =
          group.stream()
              .sorted(
                  Comparator.comparingInt(ArbitrationCandidate::priority)
                      .thenComparing(ArbitrationCandidate::profileId)
                      .thenComparing(candidate -> candidate.intent().intentId()))
              .toList();
      ArbitrationCandidate winner = ordered.getFirst();
      for (ArbitrationCandidate candidate : ordered) {
        boolean selected = candidate == winner;
        decisions.add(
            new ArbitrationDecision(
                candidate.intent().intentId(),
                candidate.profileId(),
                selected ? ArbitrationStatus.SELECTED : ArbitrationStatus.REJECTED_PRIORITY,
                selected
                    ? "selected by ascending priority, strategy ID, then signal ID"
                    : "lower priority or tie-lost to "
                        + winner.profileId()
                        + "/"
                        + winner.intent().intentId()));
      }
    }
    decisions.sort(
        Comparator.comparing(ArbitrationDecision::profileId)
            .thenComparing(ArbitrationDecision::intentId));
    return new ArbitrationResult(List.copyOf(decisions));
  }
}
