package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.dataset.RollCalendarIndex.Session;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Candidate validation and eligibility rules for causal roll evaluation. */
final class RollCandidateRules {
  private RollCandidateRules() {}

  static Map<String, Candidate> validate(String root, List<Candidate> candidates) {
    Map<String, Candidate> candidateById = new HashMap<>();
    for (Candidate candidate : candidates) {
      if (candidate.root() == null
          || !root.equals(candidate.root())
          || candidate.contractId() == null
          || candidate.contractId().isBlank()
          || candidate.expiry() == null
          || candidate.listing() == null) {
        throw RollSupport.invalid("roll candidate is invalid");
      }
      if (candidateById.put(candidate.contractId(), candidate) != null) {
        throw RollSupport.invalid("duplicate roll candidate");
      }
    }
    return candidateById;
  }

  static boolean hasMissingCutoff(String root, List<Candidate> candidates) {
    boolean missing = false;
    for (Candidate candidate : candidates) {
      if (candidate.approvedCutoff() == null
          || candidate.cutoffReference() == null
          || candidate.cutoffReference().isBlank()
          || candidate.cutoffKind() == null
          || ("GC".equals(root) && candidate.cutoffKind() != CutoffKind.FIRST_NOTICE_OR_DELIVERY)) {
        missing = true;
      }
    }
    return missing;
  }

  static List<Candidate> eligible(
      List<Candidate> candidates,
      Instant effective,
      Session session,
      Instant horizon,
      LocalDate lastExpiry) {
    List<Candidate> eligible = new ArrayList<>();
    for (Candidate candidate : candidates) {
      if (RollDecisionFactory.isSafe(
          candidate, effective, session.tradingDate(), horizon, lastExpiry)) {
        eligible.add(candidate);
      }
    }
    return eligible;
  }

  static List<Candidate> safe(
      List<Candidate> eligible,
      Map<String, ReducedBucket> dailyByKey,
      Session prior,
      Map<String, Long> volumes) {
    List<Candidate> safe = new ArrayList<>();
    for (Candidate candidate : eligible) {
      Optional<Long> volume =
          RollCalendarIndex.volumeFor(dailyByKey, candidate.contractId(), prior.tradingDate());
      if (volume.isPresent()) {
        volumes.put(candidate.contractId(), volume.get());
        safe.add(candidate);
      }
    }
    return safe;
  }

  static Outcome select(Candidate incumbent, List<Candidate> safe, Map<String, Long> volumes) {
    if (incumbent == null) {
      Candidate selected = RollDecisionFactory.best(safe, volumes);
      return new Outcome(selected, selected == null ? "NO_SAFE_SUCCESSOR" : "WARMUP_SELECTED");
    }
    if (!safe.contains(incumbent)) {
      List<Candidate> successors =
          safe.stream().filter(candidate -> candidate != incumbent).toList();
      Candidate selected = RollDecisionFactory.best(successors, volumes);
      return new Outcome(selected, selected == null ? "NO_SAFE_SUCCESSOR" : "MANDATORY_SWITCH");
    }
    Candidate bestSuccessor =
        RollDecisionFactory.best(
            safe.stream().filter(candidate -> candidate != incumbent).toList(), volumes);
    if (bestSuccessor != null
        && volumes.get(bestSuccessor.contractId()) > volumes.get(incumbent.contractId())) {
      return new Outcome(bestSuccessor, "VOLUME_SWITCH");
    }
    return new Outcome(incumbent, "INCUMBENT_STAYS");
  }

  record Outcome(Candidate selected, String reason) {}
}
