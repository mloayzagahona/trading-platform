package com.melg.trading.backtesting;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import java.util.List;
import java.util.Objects;

/**
 * Drives replay in deterministic order: each base bar flows through the aggregation stage, and
 * every bar newly closed at that bar's close instant is delivered as exactly one immutable snapshot
 * at that watermark. Delivery is synchronous and in replay order, so a snapshot is never delivered
 * before the availability of the bars it includes.
 */
public final class ReplayCoordinator {
  public void replay(
      BarSource source, BarAggregation aggregation, MarketSnapshotListener listener) {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(aggregation, "aggregation");
    Objects.requireNonNull(listener, "listener");
    try (var bars = source.open()) {
      bars.sequential()
          .forEachOrdered(bar -> {
            List<CandleBar> closed = aggregation.accept(bar);
            if (!closed.isEmpty()) {
              listener.onSnapshot(
                  new MarketSnapshot(bar.end(), closed.stream().map(BarClosed::new).toList()));
            }
          });
    }
    // End-of-stream completeness (for example, trailing scheduled minutes) can only be judged once
    // no further bars will arrive.
    aggregation.finish();
  }
}
