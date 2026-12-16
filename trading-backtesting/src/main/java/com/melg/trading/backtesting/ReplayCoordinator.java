package com.melg.trading.backtesting;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Drives replay in deterministic order. Each aggregation batch yields one snapshot at the entries'
 * common close. Before synchronous delivery, logical replay time advances to include the snapshot's
 * latest bar availability.
 */
public final class ReplayCoordinator {
  public void replay(
      BarSource source, BarAggregation aggregation, MarketSnapshotListener listener) {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(aggregation, "aggregation");
    Objects.requireNonNull(listener, "listener");
    Instant replayTime = Instant.MIN;
    Instant lastWatermark = Instant.MIN;
    try (var bars = source.open()) {
      var orderedBars = bars.sequential().iterator();
      while (orderedBars.hasNext()) {
        CandleBar bar = orderedBars.next();
        if (bar.availableAt().isAfter(replayTime)) {
          replayTime = bar.availableAt();
        }
        List<CandleBar> closed = aggregation.accept(bar);
        if (!closed.isEmpty()) {
          MarketSnapshot snapshot =
              MarketSnapshot.forReplay(replayTime, closed.stream().map(BarClosed::new).toList());
          if (!snapshot.watermark().isAfter(lastWatermark)) {
            throw new IllegalArgumentException(
                "Snapshot watermarks must increase: " + snapshot.watermark());
          }
          replayTime = snapshot.publishedAt();
          lastWatermark = snapshot.watermark();
          listener.onSnapshot(snapshot);
        }
      }
    }
    // End-of-stream completeness (for example, trailing scheduled minutes) can only be judged once
    // no further bars will arrive.
    aggregation.finish();
  }
}
