package com.melg.trading.core;

import java.util.List;

/**
 * Stateful aggregation stage between the ordered base-bar stream and snapshot publication. It
 * accepts base bars in replay order and returns every bar newly closed at that point — the base bar
 * itself when its close falls inside the replay range, plus any aggregate bar whose bucket just
 * completed. Forming buckets are withheld: nothing is finalized until a bucket's last scheduled
 * minute arrives.
 */
public interface BarAggregation {
  /** Accepts one base bar and returns the newly closed bars, all sharing one close instant. */
  List<CandleBar> accept(CandleBar baseBar);

  /**
   * Signals end-of-stream. The stage validates any completeness obligation that can only be judged
   * once no further bars will arrive — for example, that no scheduled in-range minute is missing at
   * the tail of the stream. A forming bucket is never finalized here. Default: nothing to check.
   */
  default void finish() {}
}
