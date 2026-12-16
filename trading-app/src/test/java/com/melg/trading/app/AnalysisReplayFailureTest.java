package com.melg.trading.app;

import static com.melg.trading.app.AnalysisReplayFixture.OUTPUT;
import static com.melg.trading.app.AnalysisReplayFixture.START;
import static com.melg.trading.app.AnalysisReplayFixture.readyProvider;
import static com.melg.trading.app.AnalysisReplayFixture.replayArgs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.AnalysisReplayFixture.ProviderFactory;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.analysis.CapabilityId;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies fail-closed replay while preserving delivery to snapshot Observers. */
class AnalysisReplayFailureTest {
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void laterProviderFailurePreventsResultDeliveryAndSuccessManifest(
      boolean withResultObserver, @TempDir Path results) throws Exception {
    var watermark = START.plusSeconds(60);
    var snapshots = new ArrayList<Instant>();
    var upstreamResults = new ArrayList<AnalysisResult>();
    var observed = new ArrayList<List<AnalysisResult>>();
    var failed = new CapabilityId("failed");
    var failing =
        new ProviderFactory(
            new AnalysisProviderDescriptor(
                "failing", "1", AnalysisApi.CURRENT, Set.of(failed), Set.of(OUTPUT)),
            () ->
                (snapshot, inputs) -> {
                  upstreamResults.add(inputs.get(OUTPUT));
                  throw new IllegalStateException("failure fixture");
                });

    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("testUpstream", readyProvider("upstream", OUTPUT, Set.of()));
      beans.registerSingleton("testFailing", failing);
      MarketSnapshotListener snapshotObserver = snapshot -> snapshots.add(snapshot.watermark());
      beans.registerSingleton("testSnapshotObserver", snapshotObserver);
      if (withResultObserver) {
        AnalysisResultListener resultObserver = (snapshot, batch) -> observed.add(batch);
        beans.registerSingleton("testResultObserver", resultObserver);
      }
    });

    var failure =
        assertThrows(IllegalStateException.class, () -> application.run(replayArgs(results)));
    assertTrue(failure.getMessage().contains("analysis provider=failing capabilities=[failed]"));
    assertTrue(failure.getMessage().contains("watermark=" + watermark));
    assertEquals(List.of(watermark), snapshots);
    assertEquals(
        List.of(OUTPUT), upstreamResults.stream().map(AnalysisResult::capabilityId).toList());
    assertTrue(observed.isEmpty());
    try (var files = Files.list(results)) {
      assertTrue(files.findAny().isEmpty());
    }
  }
}
