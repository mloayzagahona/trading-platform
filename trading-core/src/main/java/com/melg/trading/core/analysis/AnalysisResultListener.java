package com.melg.trading.core.analysis;

import com.melg.trading.core.MarketSnapshot;
import java.util.List;

/** Observer receiving the ordered analysis results produced for a completed snapshot. */
@FunctionalInterface
public interface AnalysisResultListener {
  void onResults(MarketSnapshot snapshot, List<AnalysisResult> results);
}
