package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.CsvM1Materializer.M1Materialization;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Derives the common eight-frame snapshot contract from verified CSV M1 rows. */
final class CsvSnapshotMaterializer {
  private CsvSnapshotMaterializer() {}

  static SnapshotHandle materialize(
      DatasetId id,
      CanonicalCsvSnapshotRepository.Inputs inputs,
      CsvSnapshotManifest manifest,
      List<MinuteBar> rows,
      RevocationGate revocations) {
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
    M1Materialization m1 = CsvM1Materializer.materialize(mapping, rows, decisions);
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
        throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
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
    return new CsvSnapshotHandle(id, metadata, bars, revocations);
  }

  private static void addBar(
      Map<String, Map<MarketFrame, NavigableMap<Instant, SnapshotBar>>> bars, SnapshotBar bar) {
    bars.computeIfAbsent(bar.contractId(), unused -> new LinkedHashMap<>())
        .computeIfAbsent(bar.frame(), unused -> new TreeMap<>())
        .put(bar.start(), bar);
  }

  private static Comparator<ReducedBucket> byKey() {
    return Comparator.comparing(
        (ReducedBucket bucket) -> bucket.definition().key(), CalendarBucketMapper.keyOrder());
  }
}
