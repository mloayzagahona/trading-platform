package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class CsvM1Materializer {
  private CsvM1Materializer() {}

  static M1Materialization materialize(
      BucketMapping mapping, List<MinuteBar> rows, List<RollDecision> decisions) {
    Map<Key, List<Membership>> memberships = new HashMap<>();
    for (Membership membership : mapping.memberships()) {
      memberships.computeIfAbsent(membership.bucket(), unused -> new ArrayList<>()).add(membership);
    }
    Map<String, MinuteBar> observed = new LinkedHashMap<>();
    for (MinuteBar bar : rows) {
      ReferenceSupport.validateBar(bar);
      observed.put(identity(bar.contractId(), bar.barStart()), bar);
    }
    List<Definition> m1Definitions =
        mapping.definitions().stream()
            .filter(definition -> definition.key().frame() == MarketFrame.M1)
            .sorted(
                Comparator.<Definition, String>comparing(
                        definition -> definition.key().contractId())
                    .thenComparing(definition -> definition.key().start()))
            .toList();
    List<ReducedBucket> buckets = new ArrayList<>();
    List<StrictEligibility> eligibility = new ArrayList<>();
    Set<String> matched = new HashSet<>();
    for (Definition definition : m1Definitions) {
      List<Membership> bucketMemberships = memberships.getOrDefault(definition.key(), List.of());
      if (bucketMemberships.size() != 1) {
        throw corrupt();
      }
      Membership membership = bucketMemberships.getFirst();
      if (!membership.minuteStart().equals(definition.key().start())) {
        throw corrupt();
      }
      String key = identity(definition.key().contractId(), definition.key().start());
      MinuteBar bar = observed.get(key);
      ReducedBucket bucket;
      if (bar != null) {
        matched.add(key);
        if (membership.kind() != BucketMapping.MinuteKind.SCHEDULED_TRADING) {
          throw corrupt();
        }
        long unknown =
            Math.max(
                0L,
                (long) bar.expectedTradingMinutes()
                    - bar.observedMinutes()
                    - bar.verifiedNoTradeMinutes());
        CoverageAssessment coverage =
            new CoverageAssessment(
                bar.expectedTradingMinutes(),
                bar.observedMinutes(),
                bar.verifiedNoTradeMinutes(),
                0,
                unknown,
                0L);
        BucketBar bucketBar =
            new BucketBar(
                definition.key(),
                definition.actualEnd(),
                bar.open(),
                bar.high(),
                bar.low(),
                bar.close(),
                bar.volume(),
                bar.dollarVolume(),
                bar.tradeCount());
        bucket = new ReducedBucket(definition, coverage, bar.quality(), Optional.of(bucketBar));
      } else {
        long expected = 1;
        long noTrade = membership.kind() == BucketMapping.MinuteKind.VERIFIED_NO_TRADE ? 1 : 0;
        long closure = membership.kind() == BucketMapping.MinuteKind.CLOSURE ? 1 : 0;
        long unknown = membership.kind() == BucketMapping.MinuteKind.SCHEDULED_TRADING ? 1 : 0;
        Quality quality = unknown > 0 ? Quality.UNKNOWN_GAP : Quality.COMPLETE;
        bucket =
            new ReducedBucket(
                definition,
                new CoverageAssessment(expected, 0, noTrade, closure, unknown, 0L),
                quality,
                Optional.empty());
      }
      buckets.add(bucket);
      eligibility.add(m1Eligibility(definition, bucket.quality(), decisions));
    }
    if (matched.size() != rows.size()) {
      throw corrupt();
    }
    return new M1Materialization(buckets, eligibility);
  }

  private static StrictEligibility m1Eligibility(
      Definition definition, Quality quality, List<RollDecision> decisions) {
    RollDecision active = null;
    for (RollDecision decision : decisions) {
      if (decision.root().equals(definition.root())
          && !decision.effectiveTime().isAfter(definition.key().start())) {
        if (active == null || !decision.effectiveTime().isBefore(active.effectiveTime())) {
          active = decision;
        }
      }
    }
    if (active == null) {
      return new StrictEligibility(
          definition.key(), definition.root(), false, "NO_ROLL_DECISION", null);
    }
    if (active.unavailable()) {
      return new StrictEligibility(
          definition.key(), definition.root(), false, "ROLL_UNAVAILABLE", active.reference());
    }
    if (!active.selectedContractId().equals(definition.key().contractId())) {
      return new StrictEligibility(
          definition.key(), definition.root(), false, "INACTIVE_CONTRACT", active.reference());
    }
    if (quality != Quality.COMPLETE) {
      return new StrictEligibility(
          definition.key(),
          definition.root(),
          false,
          "BUCKET_" + quality.name(),
          active.reference());
    }
    return new StrictEligibility(
        definition.key(), definition.root(), true, "ACTIVE_CONTRACT", active.reference());
  }

  private static String identity(String contractId, Instant start) {
    return contractId + "|" + start;
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
  }

  record M1Materialization(List<ReducedBucket> buckets, List<StrictEligibility> eligibility) {}
}
