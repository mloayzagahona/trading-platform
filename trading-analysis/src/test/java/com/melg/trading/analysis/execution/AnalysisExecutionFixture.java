package com.melg.trading.analysis.execution;

import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

final class AnalysisExecutionFixture {
  static final CapabilityId OUTPUT = new CapabilityId("output");
  static final CapabilityId DEPENDENT = new CapabilityId("dependent");
  static final Instant TIME = Instant.parse("2026-01-01T00:00:00Z");

  private AnalysisExecutionFixture() {}

  static AnalysisConsumer consumer(AnalysisProviderFactory... providers) {
    return new AnalysisConsumer(new AnalysisProviderRegistry(List.of(providers)).resolve());
  }

  /** Factory supplying the instance specified by a test. */
  record ProviderFactory(
      AnalysisProviderDescriptor descriptor, Supplier<AnalysisInstance> instances)
      implements AnalysisProviderFactory {
    @Override
    public AnalysisInstance createInstance() {
      return instances.get();
    }
  }

  static AnalysisProviderFactory provider(
      String id, CapabilityId output, Set<CapabilityId> required, AnalysisInstance instance) {
    return new ProviderFactory(descriptor(id, output, required), () -> instance);
  }

  static AnalysisProviderDescriptor descriptor(
      String id, CapabilityId output, Set<CapabilityId> required) {
    return new AnalysisProviderDescriptor(id, "1", AnalysisApi.CURRENT, Set.of(output), required);
  }

  static MarketSnapshot snapshot(Instant end) {
    var bar =
        new CandleBar(
            "test",
            Timeframe.MINUTE_1,
            end.minusSeconds(60),
            end,
            end,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    return new MarketSnapshot(end, List.of(new BarClosed(bar)));
  }
}
