package com.melg.trading.backtesting;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import java.util.function.Consumer;

public final class ReplayCoordinator {
  public void replay(BarSource source, Consumer<BarClosed> onBarClosed) {
    try (var bars = source.open()) {
      bars.sequential().forEachOrdered(bar -> onBarClosed.accept(new BarClosed(bar)));
    }
  }
}
