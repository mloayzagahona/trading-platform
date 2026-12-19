package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.dataset.RollCalendarIndex.Session;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Evaluates causal roll decisions for one frozen root. */
final class RollRootSelector {
  private RollRootSelector() {}

  static void selectRoot(
      String root,
      List<Session> sessions,
      List<Candidate> candidates,
      Map<String, ReducedBucket> dailyByKey,
      RollPolicy policy,
      Instant closedThrough,
      List<RollDecision> decisions) {
    Map<String, Candidate> candidateById = RollCandidateRules.validate(root, candidates);
    boolean missingCutoff = RollCandidateRules.hasMissingCutoff(root, candidates);
    String incumbentId = null;
    LocalDate lastExpiry = null;
    for (int index = 1; index < sessions.size(); index++) {
      Session session = sessions.get(index);
      if (session.open().isAfter(closedThrough)) {
        break;
      }
      Instant effective = session.open();
      Session prior = sessions.get(index - 1);
      Long incumbentVolume =
          RollCalendarIndex.volumeFor(dailyByKey, incumbentId, prior.tradingDate()).orElse(null);
      if (index < policy.warmupSessions()) {
        decisions.add(
            RollDecisionFactory.unavailable(
                root, incumbentId, effective, null, policy, "MISSING_WARMUP", List.of()));
        continue;
      }
      if (missingCutoff) {
        decisions.add(
            RollDecisionFactory.unavailable(
                root,
                incumbentId,
                effective,
                incumbentVolume,
                policy,
                "MISSING_CUTOFF",
                List.of()));
        continue;
      }
      Instant horizon =
          index + 1 < sessions.size() ? sessions.get(index + 1).open() : session.close();
      List<Candidate> eligible =
          RollCandidateRules.eligible(candidates, effective, session, horizon, lastExpiry);
      Candidate incumbent = incumbentId == null ? null : candidateById.get(incumbentId);
      Map<String, Long> volumes = new LinkedHashMap<>();
      List<Candidate> safe = RollCandidateRules.safe(eligible, dailyByKey, prior, volumes);
      if (safe.size() < eligible.size()) {
        decisions.add(
            RollDecisionFactory.unavailable(
                root,
                incumbentId,
                effective,
                incumbentVolume,
                policy,
                "MISSING_HISTORY",
                List.of()));
        continue;
      }
      var outcome = RollCandidateRules.select(incumbent, safe, volumes);
      if (outcome.selected() == null) {
        decisions.add(
            RollDecisionFactory.unavailable(
                root,
                incumbentId,
                effective,
                incumbentVolume,
                policy,
                outcome.reason(),
                RollDecisionFactory.references(root, incumbentId, null, prior.tradingDate())));
        continue;
      }
      decisions.add(
          new RollDecision(
              root,
              incumbentId,
              outcome.selected().contractId(),
              effective,
              effective,
              incumbentVolume,
              volumes.get(outcome.selected().contractId()),
              outcome.reason(),
              RollDecisionFactory.references(
                  root, incumbentId, outcome.selected().contractId(), prior.tradingDate()),
              policy.digest()));
      incumbentId = outcome.selected().contractId();
      lastExpiry = outcome.selected().expiry();
    }
  }
}
