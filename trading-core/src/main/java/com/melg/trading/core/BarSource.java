package com.melg.trading.core;

import java.util.stream.Stream;

@FunctionalInterface
public interface BarSource {
  /** Opens a stream of closed bars in replay order. The caller closes the stream. */
  Stream<CandleBar> open();
}
