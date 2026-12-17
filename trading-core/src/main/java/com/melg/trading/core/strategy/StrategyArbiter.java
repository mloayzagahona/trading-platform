package com.melg.trading.core.strategy;

/** Same-watermark intent arbitration seam invoked after all enabled strategies evaluate. */
public interface StrategyArbiter {
  ArbitrationResult arbitrate(ArbitrationRequest request);
}
