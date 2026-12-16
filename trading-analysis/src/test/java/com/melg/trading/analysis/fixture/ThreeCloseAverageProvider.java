package com.melg.trading.analysis.fixture;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;

/**
 * Factory-pattern test fixture; the arithmetic mean is rounded to eight decimal places, half up.
 */
public final class ThreeCloseAverageProvider implements AnalysisProviderFactory {
  public static final CapabilityId CAPABILITY = new CapabilityId("test.average-three");
  private static final AnalysisProviderDescriptor DESCRIPTOR =
      new AnalysisProviderDescriptor(
          "test-average", "1", AnalysisApi.CURRENT, Set.of(CAPABILITY), Set.of());

  @Override
  public AnalysisProviderDescriptor descriptor() {
    return DESCRIPTOR;
  }

  @Override
  public AnalysisInstance createInstance() {
    var closes = new ArrayDeque<BigDecimal>();
    return (snapshot, inputs) -> {
      snapshot.entries().stream()
          .map(entry -> entry.bar())
          .filter(bar -> bar.timeframe() == Timeframe.MINUTE_1 && !bar.truncated())
          .forEach(bar -> {
            closes.addLast(bar.close());
            if (closes.size() > 3) {
              closes.removeFirst();
            }
          });
      if (closes.size() < 3) {
        return List.of(
            AnalysisResult.notReady(CAPABILITY, snapshot.watermark(), snapshot.publishedAt()));
      }
      BigDecimal mean =
          closes.stream()
              .reduce(BigDecimal.ZERO, BigDecimal::add)
              .divide(BigDecimal.valueOf(3), 8, RoundingMode.HALF_UP);
      return List.of(
          AnalysisResult.ready(CAPABILITY, snapshot.watermark(), mean, snapshot.publishedAt()));
    };
  }
}
