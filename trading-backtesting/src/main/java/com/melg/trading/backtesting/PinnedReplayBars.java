package com.melg.trading.backtesting;

import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/** Loads and closes all pinned streams once before chronological replay delivery. */
final class PinnedReplayBars {
  private PinnedReplayBars() {}

  static List<SnapshotBar> load(
      SnapshotHandle pin, ReplayRange range, Instant warmupFrom, PlannedRange authorizedCoverage) {
    Objects.requireNonNull(pin, "pin");
    Objects.requireNonNull(range, "range");
    Objects.requireNonNull(warmupFrom, "warmupFrom");
    Objects.requireNonNull(authorizedCoverage, "authorizedCoverage");
    SnapshotMetadata metadata = pin.metadata();
    Map<Series, Instant> starts = new LinkedHashMap<>();
    List<BucketSummary> summaries = new ArrayList<>();
    summaries.addAll(metadata.definitions());
    summaries.addAll(metadata.m1Definitions());
    for (BucketSummary summary : summaries) {
      Series key = new Series(summary.key().contractId(), summary.key().frame());
      Instant current = starts.getOrDefault(key, warmupFrom);
      if (summary.actualEnd().isAfter(range.start())
          && summary.key().start().isBefore(range.end())
          && summary.key().start().isBefore(current)) {
        current = summary.key().start();
      }
      starts.put(key, current);
    }
    for (Instant readFrom : starts.values()) {
      if (readFrom.isBefore(authorizedCoverage.startInclusive())
          || range.end().isAfter(authorizedCoverage.endExclusive())) {
        throw new SnapshotException(
            "DATA_ACCESS_DENIED", "REPLAY coverage does not include warmup or replay range");
      }
    }
    List<SnapshotBar> loaded = new ArrayList<>();
    for (Map.Entry<Series, Instant> entry : starts.entrySet()) {
      if (!entry.getValue().isBefore(range.end())) {
        continue;
      }
      try (Stream<SnapshotBar> stream =
          pin.find(
              entry.getKey().contractId(), entry.getKey().frame(), entry.getValue(), range.end())) {
        loaded.addAll(stream.toList());
      }
    }
    loaded.sort(
        Comparator.comparing(SnapshotBar::contractId)
            .thenComparingInt(bar -> bar.frame().ordinal())
            .thenComparing(SnapshotBar::start));
    return List.copyOf(loaded);
  }

  private record Series(String contractId, MarketFrame frame) {}
}
