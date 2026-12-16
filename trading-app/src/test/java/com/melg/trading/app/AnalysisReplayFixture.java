package com.melg.trading.app;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

final class AnalysisReplayFixture {
  static final Instant START = Instant.parse("2026-01-15T14:30:00Z");
  static final CapabilityId OUTPUT = new CapabilityId("output");

  private AnalysisReplayFixture() {}

  /** Factory supplying the provider instance specified by a test. */
  record ProviderFactory(
      AnalysisProviderDescriptor descriptor, Supplier<AnalysisInstance> instances)
      implements AnalysisProviderFactory {
    @Override
    public AnalysisInstance createInstance() {
      return instances.get();
    }
  }

  static AnalysisProviderFactory readyProvider(
      String id, CapabilityId capability, Set<CapabilityId> required, String api) {
    return new ProviderFactory(
        new AnalysisProviderDescriptor(id, "1", api, Set.of(capability), required),
        () ->
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        capability, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt())));
  }

  static AnalysisProviderFactory readyProvider(
      String id, CapabilityId capability, Set<CapabilityId> required) {
    return readyProvider(id, capability, required, AnalysisApi.CURRENT);
  }

  static CandleBar firstBar() {
    var end = START.plusSeconds(60);
    return new CandleBar(
        "test",
        Timeframe.MINUTE_1,
        START,
        end,
        end,
        0,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        1,
        false);
  }

  static String[] replayArgs(Path results) {
    var root = Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
    return new String[] {
      "--trading.market-data.start=2026-01-15T14:30:00Z",
      "--trading.market-data.end=2026-01-15T14:35:00Z",
      "--trading.market-data.csv-path=" + root.resolve("bars.csv"),
      "--trading.market-data.instrument-metadata-path=" + root.resolve("instruments.yaml"),
      "--trading.market-data.calendar-path=" + root.resolve("calendar.yaml"),
      "--trading.market-data.contract-id=MNQ-SYNTHETIC",
      "--trading.market-data.timeframes=1m",
      "--trading.market-data.calendar-revision=2026-01",
      "--trading.market-data.results-directory=" + results
    };
  }
}
