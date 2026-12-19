package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Roll-aware strict eligibility projection derived after ordered decisions exist. */
public final class RollEligibilityProjector {
  private RollEligibilityProjector() {}

  public static List<StrictEligibility> project(
      List<ReducedBucket> persistedBuckets, List<RollDecision> orderedDecisions) {
    if (persistedBuckets == null || orderedDecisions == null) {
      throw invalid("projection input is missing");
    }
    Map<String, List<RollDecision>> decisionsByRoot = new HashMap<>();
    for (RollDecision decision : orderedDecisions) {
      if (decision == null || decision.root() == null || decision.effectiveTime() == null) {
        throw invalid("roll decision is invalid");
      }
      decisionsByRoot.computeIfAbsent(decision.root(), unused -> new ArrayList<>()).add(decision);
    }
    for (List<RollDecision> decisions : decisionsByRoot.values()) {
      decisions.sort(Comparator.comparing(RollDecision::effectiveTime));
    }
    List<StrictEligibility> projection = new ArrayList<>();
    for (ReducedBucket bucket : persistedBuckets) {
      if (bucket == null || bucket.definition() == null || bucket.definition().key() == null) {
        throw invalid("projection bucket is invalid");
      }
      projection.add(
          projectBucket(
              bucket, decisionsByRoot.getOrDefault(bucket.definition().root(), List.of())));
    }
    projection.sort(
        Comparator.comparing((StrictEligibility item) -> item.bucket().contractId())
            .thenComparing(item -> item.bucket().frame().ordinal())
            .thenComparing(item -> item.bucket().start()));
    return List.copyOf(projection);
  }

  private static StrictEligibility projectBucket(
      ReducedBucket bucket, List<RollDecision> decisions) {
    Definition definition = bucket.definition();
    String contract = definition.key().contractId();
    if (bucket.quality() != Quality.COMPLETE
        || definition.partialRange()
        || definition.truncated()) {
      return new StrictEligibility(
          definition.key(), definition.root(), false, "BUCKET_" + bucket.quality().name(), null);
    }
    if (definition.key().frame() == MarketFrame.W1) {
      return projectWeekly(bucket, decisions);
    }
    RollDecision active = activeAt(decisions, definition.key().start());
    if (active == null) {
      return ineligible(definition, "NO_ROLL_DECISION", null);
    }
    if (active.unavailable()) {
      return ineligible(definition, "ROLL_UNAVAILABLE", active.reference());
    }
    if (!Objects.equals(active.selectedContractId(), contract)) {
      return ineligible(definition, "INACTIVE_CONTRACT", active.reference());
    }
    return new StrictEligibility(
        definition.key(), definition.root(), true, "ACTIVE_CONTRACT", active.reference());
  }

  private static StrictEligibility projectWeekly(
      ReducedBucket bucket, List<RollDecision> decisions) {
    Definition definition = bucket.definition();
    Instant start = definition.key().start();
    Instant end = definition.actualEnd();
    RollDecision baseline = activeAt(decisions, start);
    if (baseline == null) {
      return ineligible(definition, "NO_ROLL_DECISION", null);
    }
    RollDecision switchDecision = null;
    RollDecision unavailableDecision = baseline.unavailable() ? baseline : null;
    String previous = baseline.selectedContractId();
    for (RollDecision decision : decisions) {
      if (!decision.effectiveTime().isAfter(start) || !decision.effectiveTime().isBefore(end)) {
        continue;
      }
      if (decision.unavailable()) {
        if (unavailableDecision == null) {
          unavailableDecision = decision;
        }
        continue;
      }
      if (!Objects.equals(decision.selectedContractId(), previous)) {
        if (switchDecision == null) {
          switchDecision = decision;
        }
        previous = decision.selectedContractId();
      }
    }
    if (switchDecision != null) {
      return ineligible(definition, "ROLL_PARTIAL_WEEK", switchDecision.reference());
    }
    if (unavailableDecision != null) {
      return ineligible(definition, "ROLL_UNAVAILABLE", unavailableDecision.reference());
    }
    if (!Objects.equals(baseline.selectedContractId(), definition.key().contractId())) {
      return ineligible(definition, "INACTIVE_CONTRACT", baseline.reference());
    }
    return new StrictEligibility(
        definition.key(), definition.root(), true, "ACTIVE_CONTRACT", baseline.reference());
  }

  private static RollDecision activeAt(List<RollDecision> decisions, Instant instant) {
    RollDecision active = null;
    for (RollDecision decision : decisions) {
      if (!decision.effectiveTime().isAfter(instant)) {
        active = decision;
      }
    }
    return active;
  }

  private static StrictEligibility ineligible(
      Definition definition, String reason, String decisionReference) {
    return new StrictEligibility(
        definition.key(), definition.root(), false, reason, decisionReference);
  }

  private static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_ROLL_INVALID", reason);
  }
}
