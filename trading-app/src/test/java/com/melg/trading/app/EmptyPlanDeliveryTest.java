package com.melg.trading.app;

import static com.melg.trading.app.AnalysisReplayFixture.START;
import static com.melg.trading.app.AnalysisReplayFixture.replayArgs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.AnalysisResultListener;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the restructured seam notifies result listeners even when the plan is empty. */
class EmptyPlanDeliveryTest {
  @Test
  void emptyPlanDeliversEmptyImmutableBatchesAfterAnalysis(@TempDir Path results) {
    var events = new ArrayList<String>();
    var batches = new ArrayList<List<com.melg.trading.core.analysis.AnalysisResult>>();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      MarketSnapshotListener snapshotObserver =
          snapshot -> events.add("snapshot:" + snapshot.watermark());
      AnalysisResultListener resultObserver =
          (snapshot, resultsBatch) -> {
            events.add("results:" + snapshot.watermark());
            batches.add(resultsBatch);
          };
      AnalysisBatchListener batchObserver =
          batch -> events.add("batch:" + batch.snapshot().watermark());
      beans.registerSingleton("testSnapshotObserver", snapshotObserver);
      beans.registerSingleton("testResultObserver", resultObserver);
      beans.registerSingleton("testBatchObserver", batchObserver);
    });
    try (var context = application.run(replayArgs(results))) {
      assertTrue(context.isActive());
    }

    List<Instant> watermarks =
        IntStream.rangeClosed(1, 5).mapToObj(i -> START.plusSeconds(i * 60L)).toList();
    assertEquals(5, batches.size());
    for (int i = 0; i < watermarks.size(); i++) {
      Instant watermark = watermarks.get(i);
      assertEquals(List.of(), batches.get(i));
      assertThrows(UnsupportedOperationException.class, batches.get(i)::clear);
      assertEquals(
          List.of("snapshot:" + watermark, "results:" + watermark, "batch:" + watermark),
          events.subList(i * 3, i * 3 + 3));
    }
  }

  @Test
  void noListenersLeavesReplayUnchanged(@TempDir Path results) {
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSnapshotObserver", (MarketSnapshotListener) snapshot -> {});
    });
    try (var context = application.run(replayArgs(results))) {
      assertTrue(context.isActive());
    }
    assertTrue(java.nio.file.Files.exists(results.resolve("manifest.json")));
  }

  @Test
  void batchListenerReceivesEvidenceWithNumericResults(@TempDir Path results) {
    var observed = new ArrayList<com.melg.trading.core.analysis.AnalysisBatch>();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "testProvider",
          new AnalysisReplayFixture.ProviderFactory(
              new com.melg.trading.core.analysis.AnalysisProviderDescriptor(
                  "evidence-provider",
                  "1",
                  com.melg.trading.core.analysis.AnalysisApi.CURRENT,
                  Set.of(AnalysisReplayFixture.OUTPUT),
                  Set.of()),
              () ->
                  new com.melg.trading.core.analysis.AnalysisInstance() {
                    private int count;

                    @Override
                    public List<com.melg.trading.core.analysis.AnalysisResult> onSnapshot(
                        com.melg.trading.core.MarketSnapshot snapshot,
                        java.util.Map<
                                com.melg.trading.core.analysis.CapabilityId,
                                com.melg.trading.core.analysis.AnalysisResult>
                            upstream) {
                      count++;
                      return List.of(
                          count >= 2
                              ? com.melg.trading.core.analysis.AnalysisResult.ready(
                                  AnalysisReplayFixture.OUTPUT,
                                  snapshot.watermark(),
                                  java.math.BigDecimal.ONE,
                                  snapshot.publishedAt())
                              : com.melg.trading.core.analysis.AnalysisResult.notReady(
                                  AnalysisReplayFixture.OUTPUT,
                                  snapshot.watermark(),
                                  snapshot.publishedAt()));
                    }

                    @Override
                    public List<com.melg.trading.core.analysis.EvidenceResult> evidenceOnSnapshot(
                        com.melg.trading.core.MarketSnapshot snapshot,
                        java.util.Map<
                                com.melg.trading.core.analysis.CapabilityId,
                                com.melg.trading.core.analysis.AnalysisResult>
                            upstream) {
                      if (count < 2) {
                        return List.of();
                      }
                      return List.of(
                          new com.melg.trading.core.analysis.EvidenceResult(
                              AnalysisReplayFixture.OUTPUT,
                              snapshot.watermark(),
                              snapshot.watermark().minusSeconds(60),
                              "ev-" + count,
                              "TEST",
                              "LONG",
                              List.of(),
                              null,
                              "g1",
                              snapshot.watermark().plusSeconds(300),
                              java.util.Map.of()));
                    }
                  }));
      beans.registerSingleton("testBatchObserver", (AnalysisBatchListener) observed::add);
    });
    try (var context = application.run(replayArgs(results))) {
      assertTrue(context.isActive());
    }
    assertEquals(5, observed.size());
    assertTrue(observed.getFirst().evidence().isEmpty());
    for (int i = 1; i < observed.size(); i++) {
      var batch = observed.get(i);
      assertEquals(1, batch.evidence().size());
      assertEquals(
          batch.snapshot().watermark().minusSeconds(60), batch.evidence().getFirst().availableAt());
    }
  }
}
