package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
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
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** Derives the common eight-frame snapshot contract from verified CSV M1 rows. */
final class CsvSnapshotMaterializer {
  private CsvSnapshotMaterializer() {}

  static SnapshotHandle materialize(
      DatasetId id,
      CanonicalCsvSnapshotRepository.Inputs inputs,
      CsvSnapshotManifest manifest,
      List<MinuteBar> rows) {
    Map<String, PlannedRange> listing = new LinkedHashMap<>();
    inputs
        .marketData()
        .contracts()
        .forEach(tick -> listing.put(tick.contractId(), inputs.coveredRange()));
    BucketMapping mapping =
        CalendarBucketMapper.map(
            inputs.marketData(), inputs.calendars(), listing, inputs.closedThrough());
    List<ReducedBucket> aggregates =
        ReferenceCandleReducer.reduce(mapping, rows.stream()).stream().sorted(byKey()).toList();
    List<ReducedBucket> daily =
        aggregates.stream()
            .filter(bucket -> bucket.definition().key().frame() == MarketFrame.D1)
            .toList();
    List<RollDecision> decisions =
        CausalRollSelector.select(
            inputs.policy(), inputs.calendars(), daily, inputs.closedThrough());
    List<StrictEligibility> aggregateEligibility =
        RollEligibilityProjector.project(aggregates, decisions);
    M1Materialization m1 = materializeM1(mapping, rows, decisions);
    CoverageAssessment m1Coverage = MinuteCoverage.assess(inputs.marketData(), rows.stream());
    var metadata =
        CsvSnapshotMetadata.build(
            inputs.profileId(),
            id,
            inputs,
            manifest,
            aggregates,
            m1.buckets(),
            decisions,
            aggregateEligibility,
            m1Coverage);
    Map<Key, StrictEligibility> aggregateEligibilityByKey = new HashMap<>();
    aggregateEligibility.forEach(item -> aggregateEligibilityByKey.put(item.bucket(), item));
    Map<String, Map<MarketFrame, NavigableMap<Instant, SnapshotBar>>> bars = new LinkedHashMap<>();
    for (ReducedBucket bucket : aggregates) {
      if (bucket.bar().isEmpty()) {
        continue;
      }
      StrictEligibility eligibility = aggregateEligibilityByKey.get(bucket.definition().key());
      if (eligibility == null) {
        throw corrupt();
      }
      SnapshotBar snapshotBar =
          new SnapshotBar(
              bucket.bar().orElseThrow(),
              bucket.definition().tradingDate(),
              bucket.definition().weekMonday(),
              bucket.coverage(),
              bucket.quality(),
              eligibility);
      addBar(bars, snapshotBar);
    }
    for (int index = 0; index < m1.buckets().size(); index++) {
      ReducedBucket bucket = m1.buckets().get(index);
      if (bucket.bar().isPresent()) {
        SnapshotBar snapshotBar =
            new SnapshotBar(
                bucket.bar().orElseThrow(),
                bucket.definition().tradingDate(),
                bucket.definition().weekMonday(),
                bucket.coverage(),
                bucket.quality(),
                m1.eligibility().get(index));
        addBar(bars, snapshotBar);
      }
    }
    return new CsvSnapshotHandle(id, metadata, bars);
  }

  private static void addBar(
      Map<String, Map<MarketFrame, NavigableMap<Instant, SnapshotBar>>> bars, SnapshotBar bar) {
    bars.computeIfAbsent(bar.contractId(), unused -> new LinkedHashMap<>())
        .computeIfAbsent(bar.frame(), unused -> new TreeMap<>())
        .put(bar.start(), bar);
  }

  private static M1Materialization materializeM1(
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
                unknown);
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
                new CoverageAssessment(expected, 0, noTrade, closure, unknown),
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

  private static Comparator<ReducedBucket> byKey() {
    return Comparator.comparing((ReducedBucket bucket) -> bucket.definition().key().contractId())
        .thenComparing(bucket -> bucket.definition().key().frame().ordinal())
        .thenComparing(bucket -> bucket.definition().key().start());
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
  }

  private record M1Materialization(
      List<ReducedBucket> buckets, List<StrictEligibility> eligibility) {}
}
