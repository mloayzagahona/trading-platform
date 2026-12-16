package com.melg.trading.app;

import static com.melg.trading.app.AnalysisReplayFixture.START;
import static com.melg.trading.app.AnalysisReplayFixture.firstBar;
import static com.melg.trading.app.AnalysisReplayFixture.replayArgs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.AnalysisReplayFixture.ProviderFactory;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Captures the batches delivered by the result Observer during real application replay. */
class AnalysisResultReplayTest {
  private static final CapabilityId FIRST = new CapabilityId("b-count");
  private static final CapabilityId SECOND = new CapabilityId("z-count");
  private static final CapabilityId DERIVED = new CapabilityId("a-derived");

  @Test
  void publishesCompleteImmutableBatchesInProviderAndCapabilityOrder(@TempDir Path results) {
    var snapshots = new ArrayList<MarketSnapshot>();
    var observed = new ArrayList<ObservedResults>();
    var application = TradingApplication.application();
    application.addPrimarySources(Set.of(ProviderConfiguration.class));
    application.addInitializers(context -> {
      MarketSnapshotListener snapshotObserver = snapshots::add;
      AnalysisResultListener resultObserver =
          (snapshot, batch) -> observed.add(new ObservedResults(snapshot, batch));
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSnapshotObserver", snapshotObserver);
      beans.registerSingleton("testResultObserver", resultObserver);
    });
    try (var context = application.run(replayArgs(results))) {
      assertTrue(context.isActive());
    }

    List<Instant> expectedWatermarks =
        IntStream.rangeClosed(1, 5).mapToObj(minute -> START.plusSeconds(minute * 60L)).toList();
    assertEquals(expectedWatermarks, snapshots.stream().map(MarketSnapshot::watermark).toList());
    assertEquals(snapshots, observed.stream().map(ObservedResults::snapshot).toList());
    for (int index = 0; index < observed.size(); index++) {
      var batch = observed.get(index).results();
      var watermark = expectedWatermarks.get(index);
      var count = BigDecimal.valueOf(index + 1L);
      assertEquals(
          List.of(
              AnalysisResult.ready(FIRST, watermark, count, watermark),
              AnalysisResult.ready(SECOND, watermark, count, watermark),
              AnalysisResult.ready(DERIVED, watermark, count, watermark)),
          batch);
      assertThrows(UnsupportedOperationException.class, batch::clear);
    }
    assertTrue(Files.exists(results.resolve("manifest.json")));
  }

  @Test
  void replaysIdenticalResultsWithFreshProviderStateInTheSameContext() throws Exception {
    var observed = new ArrayList<ObservedResults>();
    var application = TradingApplication.application();
    application.addPrimarySources(Set.of(ProviderConfiguration.class));
    application.addInitializers(context -> {
      BarSource source = () -> Stream.of(firstBar());
      AnalysisResultListener observer =
          (snapshot, results) -> observed.add(new ObservedResults(snapshot, results));
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSource", source);
      beans.registerSingleton("testResultObserver", observer);
    });
    try (var context = application.run()) {
      assertEquals(1, observed.size());
      var runner = context.getBean("replay", ApplicationRunner.class);
      runner.run(context.getBean(ApplicationArguments.class));
    }
    assertEquals(2, observed.size());
    assertEquals(observed.getFirst(), observed.getLast());
  }

  @Configuration(proxyBeanMethods = false)
  static class ProviderConfiguration {
    @Bean
    AnalysisProviderFactory dependent() {
      return new ProviderFactory(
          new AnalysisProviderDescriptor(
              "a-dependent", "1", AnalysisApi.CURRENT, Set.of(DERIVED), Set.of(FIRST)),
          () ->
              (snapshot, inputs) ->
                  List.of(
                      AnalysisResult.ready(
                          DERIVED,
                          snapshot.watermark(),
                          inputs.get(FIRST).value(),
                          snapshot.publishedAt())));
    }

    @Bean
    AnalysisProviderFactory counting() {
      return new ProviderFactory(
          new AnalysisProviderDescriptor(
              "z-counting", "1", AnalysisApi.CURRENT, Set.of(FIRST, SECOND), Set.of()),
          () -> {
            var count = new AtomicInteger();
            return (snapshot, inputs) -> {
              var value = BigDecimal.valueOf(count.incrementAndGet());
              return List.of(
                  AnalysisResult.ready(SECOND, snapshot.watermark(), value, snapshot.publishedAt()),
                  AnalysisResult.ready(FIRST, snapshot.watermark(), value, snapshot.publishedAt()));
            };
          });
    }
  }

  private record ObservedResults(MarketSnapshot snapshot, List<AnalysisResult> results) {}
}
