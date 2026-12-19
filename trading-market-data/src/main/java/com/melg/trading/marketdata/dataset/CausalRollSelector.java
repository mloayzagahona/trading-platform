package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.dataset.RollCalendarIndex.Session;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Causal roll selector using only completed prior-session evidence. */
public final class CausalRollSelector {
  private CausalRollSelector() {}

  public static List<RollDecision> select(
      RollPolicy policy,
      List<CalendarDefinition> calendars,
      List<ReducedBucket> closedDaily,
      Instant closedThrough) {
    if (policy == null || calendars == null || closedDaily == null || closedThrough == null) {
      throw RollSupport.invalid("roll policy or evidence is missing");
    }
    if (policy.warmupSessions() < 1
        || policy.version() == null
        || policy.version().isBlank()
        || policy.digest() == null
        || policy.digest().isBlank()) {
      throw RollSupport.invalid("roll policy is invalid");
    }
    Map<String, List<Session>> sessionsByRoot = RollCalendarIndex.sessionsByRoot(calendars);
    Map<String, ReducedBucket> dailyByKey = RollCalendarIndex.dailyIndex(closedDaily);
    Map<String, List<Candidate>> candidatesByRoot = RollCalendarIndex.candidatesByRoot(policy);
    List<RollDecision> decisions = new ArrayList<>();
    for (String root : candidatesByRoot.keySet().stream().sorted().toList()) {
      List<Session> sessions = sessionsByRoot.get(root);
      if (sessions == null || sessions.isEmpty()) {
        throw RollSupport.invalid("roll calendar is missing");
      }
      RollRootSelector.selectRoot(
          root, sessions, candidatesByRoot.get(root), dailyByKey, policy, closedThrough, decisions);
    }
    decisions.sort(
        Comparator.comparing(RollDecision::effectiveTime).thenComparing(RollDecision::root));
    return List.copyOf(decisions);
  }
}
