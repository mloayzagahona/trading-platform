package com.melg.trading.core.analysis;

/** Observer receiving the complete post-analysis snapshot delivery. */
@FunctionalInterface
public interface AnalysisBatchListener {
  void onBatch(AnalysisBatch batch);
}
