package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Builds ordered unavailable and selected roll decisions from eligible candidates. */
final class RollDecisionFactory {
  private RollDecisionFactory() {}

  static boolean isSafe(
      Candidate candidate,
      Instant boundary,
      LocalDate sessionDate,
      Instant horizon,
      LocalDate lastExpiry) {
    return !boundary.isBefore(candidate.listing().startInclusive())
        && boundary.isBefore(candidate.listing().endExclusive())
        && !candidate.expiry().isBefore(sessionDate)
        && (lastExpiry == null || !candidate.expiry().isBefore(lastExpiry))
        && candidate.approvedCutoff() != null
        && candidate.approvedCutoff().isAfter(horizon);
  }

  static Candidate best(List<Candidate> candidates, Map<String, Long> volumes) {
    return candidates.stream()
        .sorted(
            Comparator.comparing(
                    (Candidate candidate) -> volumes.get(candidate.contractId()),
                    Comparator.reverseOrder())
                .thenComparing(Candidate::expiry)
                .thenComparing(Candidate::contractId))
        .findFirst()
        .orElse(null);
  }

  static RollDecision unavailable(
      String root,
      String priorContractId,
      Instant effective,
      Long priorVolume,
      RollPolicy policy,
      String reason,
      List<String> references) {
    return new RollDecision(
        root,
        priorContractId,
        null,
        effective,
        effective,
        priorVolume,
        null,
        reason,
        references,
        policy.digest());
  }

  static List<String> references(
      String root, String prior, String selected, LocalDate tradingDate) {
    List<String> references = new ArrayList<>();
    if (prior != null) {
      references.add("D1:" + root + ":" + prior + ":" + tradingDate);
    }
    if (selected != null && !selected.equals(prior)) {
      references.add("D1:" + root + ":" + selected + ":" + tradingDate);
    }
    references.sort(String::compareTo);
    return List.copyOf(references);
  }
}
