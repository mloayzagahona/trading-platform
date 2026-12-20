package com.melg.trading.backtesting;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

final class ReplayPriceSelection {
  private final Map<MarketFrame, Integer> warmupBars;
  private final Map<Key, SnapshotBar> barsByKey = new HashMap<>();
  private final Map<String, List<BucketSummary>> definitionsByRoot = new HashMap<>();

  ReplayPriceSelection(
      SnapshotMetadata metadata, Map<MarketFrame, Integer> warmupBars, List<SnapshotBar> bars) {
    this.warmupBars = warmupBars;
    for (SnapshotBar bar : bars) {
      barsByKey.put(bar.key(), bar);
    }
    List<BucketSummary> definitions = new ArrayList<>(metadata.definitions());
    definitions.addAll(metadata.m1Definitions());
    for (BucketSummary summary : definitions) {
      definitionsByRoot.computeIfAbsent(summary.root(), unused -> new ArrayList<>()).add(summary);
    }
  }

  Optional<SnapshotBar> strictBar(
      String root, Optional<String> selected, MarketFrame frame, Instant watermark) {
    if (selected.isEmpty()) {
      return Optional.empty();
    }
    String contract = selected.get();
    BucketSummary latest = latestDefinition(root, contract, frame, watermark);
    if (latest == null || !latest.hasCandle()) {
      return Optional.empty();
    }
    SnapshotBar bar = barsByKey.get(latest.key());
    if (bar == null
        || bar.availability().isAfter(watermark)
        || !bar.contractId().equals(contract)
        || bar.frame() != frame
        || bar.quality() != Quality.COMPLETE
        || !bar.eligibility().eligible()
        || !bar.eligibility().root().equals(root)) {
      return Optional.empty();
    }
    return Optional.of(bar);
  }

  private BucketSummary latestDefinition(
      String root, String contract, MarketFrame frame, Instant watermark) {
    BucketSummary latest = null;
    for (BucketSummary summary : definitionsByRoot.getOrDefault(root, List.of())) {
      if (!summary.key().contractId().equals(contract)
          || summary.key().frame() != frame
          || summary.actualEnd().isAfter(watermark)) {
        continue;
      }
      if (latest == null
          || summary.actualEnd().isAfter(latest.actualEnd())
          || (summary.actualEnd().equals(latest.actualEnd())
              && summary.key().start().isAfter(latest.key().start()))) {
        latest = summary;
      }
    }
    return latest;
  }

  RootSeed seed(
      String root, Optional<String> selected, Instant asOf, Predicate<SnapshotBar> cutoff) {
    List<SnapshotBar> seeds = new ArrayList<>();
    if (selected.isPresent()) {
      String contract = selected.get();
      for (SnapshotBar bar : barsByKey.values()) {
        if (!bar.contractId().equals(contract)
            || !bar.eligibility().root().equals(root)
            || !warmupBars.containsKey(bar.frame())
            || !seedEligible(bar)
            || !cutoff.test(bar)) {
          continue;
        }
        seeds.add(bar);
      }
    }
    seeds.sort(
        Comparator.comparingInt((SnapshotBar bar) -> bar.frame().ordinal())
            .thenComparing(SnapshotBar::start));
    return new RootSeed(root, selected, asOf, seeds);
  }

  private static boolean seedEligible(SnapshotBar bar) {
    return bar.eligibility().eligible()
        || (bar.quality() == Quality.COMPLETE
            && "INACTIVE_CONTRACT".equals(bar.eligibility().reason()));
  }
}
