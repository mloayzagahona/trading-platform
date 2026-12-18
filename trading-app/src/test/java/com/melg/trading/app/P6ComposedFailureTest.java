package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.AnalysisReplayFixture.ProviderFactory;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Composed P4 application failure path for a bound required provider throwing after allocation. */
class P6ComposedFailureTest {
  private static final String PROFILE = "p6-throwing-profile";
  private static final CapabilityId CAPABILITY = new CapabilityId("p6.throwing.v1");
  private static final String PROVIDER = "p6-throwing";

  @TempDir Path results;

  @Test
  void boundProviderFailurePublishesOnlyFailedManifestWithComposedDiagnostics() throws Exception {
    var thrownAt = new ArrayList<Instant>();
    Path parent = Files.createDirectories(results.resolve("parent"));
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      var beans = context.getBeanFactory();
      var throwing =
          new ProviderFactory(
              new AnalysisProviderDescriptor(
                  PROVIDER, "1", AnalysisApi.CURRENT, Set.of(CAPABILITY), Set.of()),
              () ->
                  (snapshot, inputs) -> {
                    thrownAt.add(snapshot.watermark());
                    throw new IllegalStateException("p6 provider boom");
                  });
      var strategy =
          new StrategyProviderFactory() {
            private final StrategyProfileDescriptor descriptor =
                new StrategyProfileDescriptor(
                    PROFILE, "1", StrategyApi.CURRENT, 50, Set.of(CAPABILITY));

            @Override
            public StrategyProfileDescriptor descriptor() {
              return descriptor;
            }

            @Override
            public StrategyInstance createInstance() {
              return input -> StrategyOutcome.empty();
            }
          };
      beans.registerSingleton("p6ThrowingProvider", throwing);
      beans.registerSingleton("p6ThrowingStrategy", strategy);
    });

    var failure = assertThrows(Exception.class, () -> app.run(replayArgs(parent, PROFILE)));
    assertFalse(thrownAt.isEmpty(), "throwing provider was not invoked");
    Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
    String diagnostics = failure.getMessage() + " | " + cause.getMessage();
    assertTrue(diagnostics.contains("provider=" + PROVIDER), diagnostics);
    assertTrue(diagnostics.contains("capabilities=[" + CAPABILITY.value() + "]"), diagnostics);
    assertTrue(diagnostics.contains("watermark=" + thrownAt.getFirst()), diagnostics);

    assertFalse(Files.exists(parent.resolve("manifest.json")));
    try (var parentEntries = Files.list(parent)) {
      assertEquals(
          List.of("run-0001"), parentEntries.map(path -> path.getFileName().toString()).toList());
    }
    Path run = parent.resolve("run-0001");
    assertTrue(Files.isDirectory(run));
    try (var runEntries = Files.list(run)) {
      assertEquals(
          List.of("run-manifest.json"),
          runEntries.map(path -> path.getFileName().toString()).toList());
    }
    JsonNode manifest =
        JsonMapper.builder().build().readTree(Files.readString(run.resolve("run-manifest.json")));
    assertEquals("FAILED", manifest.get("status").asString());
    JsonNode diagnosticNode = manifest.get("diagnostic");
    assertNotNull(diagnosticNode, "failed manifest missing diagnostic");
    String diagnostic = diagnosticNode.asString();
    assertTrue(diagnostic.contains("provider=" + PROVIDER), diagnostic);
    assertTrue(diagnostic.contains("capabilities=[" + CAPABILITY.value() + "]"), diagnostic);
    assertTrue(diagnostic.contains("watermark=" + thrownAt.getFirst()), diagnostic);
  }

  private static String[] replayArgs(Path parent, String profile) {
    Path root = Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
    return new String[] {
      "--trading.market-data.start=2026-01-15T14:30:00Z",
      "--trading.market-data.end=2026-01-15T14:35:00Z",
      "--trading.market-data.csv-path=" + root.resolve("bars.csv"),
      "--trading.market-data.instrument-metadata-path=" + root.resolve("instruments.yaml"),
      "--trading.market-data.calendar-path=" + root.resolve("calendar.yaml"),
      "--trading.market-data.contract-id=MNQ-SYNTHETIC",
      "--trading.market-data.timeframes=1m",
      "--trading.market-data.calendar-revision=2026-01",
      "--trading.market-data.results-directory=" + parent,
      "--trading.strategies.enabled-profile-ids=" + profile,
      "--trading.backtesting.initial-capital=10000.00",
      "--trading.backtesting.quantity=1",
      "--trading.backtesting.max-positions-per-instrument=1",
      "--trading.backtesting.max-pending-entries-per-instrument=1",
      "--trading.backtesting.fee-per-contract-per-side=0.40",
      "--trading.backtesting.slippage-ticks-per-market-or-stop-fill=1",
      "--trading.backtesting.spread-ticks=1",
      "--trading.backtesting.price-reference=TRADE_PRICE_PROXY",
      "--trading.backtesting.ambiguous-exit-policy=STOP_FIRST",
      "--trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH",
      "--trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG",
      "--trading.backtesting.conflict-policy=REJECT_OPPOSING"
    };
  }
}
