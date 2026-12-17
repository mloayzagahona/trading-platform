package com.melg.trading.app;

import static com.melg.trading.app.P3ReplayHarness.PROFILE;
import static com.melg.trading.app.P3ReplayHarness.withClose;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** P3 independent strategy plugin composition runs. */
class P3CompositionTest {
  @Test
  void syntheticAloneWithZeroAnalysisProvidersEmitsExactlyOneLongIntention() {
    var batches = new ArrayList<StrategyEvaluationBatch>();
    var bars =
        List.of(
            bar("2026-03-09T14:01:00Z", "21499.25"),
            bar("2026-03-09T14:02:00Z", "21499.50"),
            bar("2026-03-09T14:03:00Z", "21499.75"));
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSource", (BarSource) () -> bars.stream());
      beans.registerSingleton(
          "testSynthetic",
          (StrategyProviderFactory) new SyntheticCrossStrategyProvider("21499.50", 50));
      beans.registerSingleton("testStrategyObserver", (StrategyEvaluationListener) batches::add);
    });
    try (var context =
        application.run(
            "--trading.strategies.enabled-profile-ids="
                + SyntheticCrossStrategyProvider.PROFILE_ID)) {
      assertTrue(context.isActive());
    }
    assertEquals(3, batches.size());
    for (var batch : batches) {
      assertEquals(1, batch.evaluations().size());
      assertEquals(
          SyntheticCrossStrategyProvider.PROFILE_ID, batch.evaluations().getFirst().profileId());
    }
    assertTrue(batches.get(0).evaluations().getFirst().outcome().intents().isEmpty());
    assertEquals(1, batches.get(1).evaluations().getFirst().outcome().intents().size());
    var intent = batches.get(1).evaluations().getFirst().outcome().intents().getFirst();
    assertEquals(Direction.LONG, intent.direction());
    assertEquals(new BigDecimal("21499.50"), intent.entryPrice());
    assertTrue(batches.get(2).evaluations().getFirst().outcome().intents().isEmpty());
    assertEquals(0, batches.get(0).arbitration().decisions().size());
    assertEquals(1, batches.get(1).arbitration().decisions().size());
    assertEquals(0, batches.get(2).arbitration().decisions().size());
    assertEquals(
        ArbitrationStatus.SELECTED, batches.get(1).arbitration().decisions().getFirst().status());
  }

  @Test
  void ttfmInstalledButDisabledReceivesZeroEvaluationsAndTraceMatchesTtfmAlone() {
    var ttfmOnly = smallSpringBatch(List.of(), List.of(PROFILE));
    var withDisabledSynthetic =
        smallSpringBatch(
            List.of(new SyntheticCrossStrategyProvider("21499.50", 50)), List.of(PROFILE));
    assertTrue(
        ttfmOnly.stream()
            .flatMap(batch -> batch.evaluations().stream())
            .noneMatch(e -> e.profileId().equals(SyntheticCrossStrategyProvider.PROFILE_ID)));
    assertTrue(
        withDisabledSynthetic.stream()
            .flatMap(batch -> batch.evaluations().stream())
            .noneMatch(e -> e.profileId().equals(SyntheticCrossStrategyProvider.PROFILE_ID)));
    assertEquals(logicalTtfm(ttfmOnly), logicalTtfm(withDisabledSynthetic));
  }

  @Test
  void neitherProfileEnabledYieldsZeroEvaluationsIntentionsAndWinners() {
    var batches = new ArrayList<StrategyEvaluationBatch>();
    var calendar = P3ReplayHarness.calendar();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "testSource", (BarSource) () -> Stream.of(bar("2026-03-09T14:01:00Z", "21499.25")));
      beans.registerSingleton(
          "testDetector", (AnalysisProviderFactory) new TtfmDetectorProvider(calendar));
      beans.registerSingleton(
          "testTtfm",
          (StrategyProviderFactory)
              new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), calendar));
      beans.registerSingleton(
          "testSynthetic",
          (StrategyProviderFactory) new SyntheticCrossStrategyProvider("21499.50", 50));
      beans.registerSingleton("testStrategyObserver", (StrategyEvaluationListener) batches::add);
    });
    try (var context = application.run()) {
      assertTrue(context.isActive());
    }
    assertEquals(1, batches.size());
    assertTrue(batches.getFirst().evaluations().isEmpty());
    assertTrue(batches.getFirst().arbitration().decisions().isEmpty());
    assertTrue(batches.getFirst().protectiveRequests().isEmpty());
  }

  @Test
  void bothEnabledSameDirectionUsesPriorityThenStableProfileId() {
    var priorityTtfm =
        P3ReplayHarness.replay(
            "bars.csv",
            Instant.parse("2026-03-09T14:05:00Z"),
            Map.of(),
            Map.of(),
            List.of(new SyntheticCrossStrategyProvider("21499.50", 100)),
            List.of(PROFILE, SyntheticCrossStrategyProvider.PROFILE_ID));
    var atDecision = at(priorityTtfm, Instant.parse("2026-03-09T14:00:00Z"));
    assertEquals(2, atDecision.evaluations().size());
    assertTrue(atDecision.evaluations().stream().allMatch(e -> e.outcome().intents().size() == 1));
    assertEquals(1, atDecision.arbitration().selected().size());
    assertEquals(PROFILE, atDecision.arbitration().selected().getFirst().profileId());
    assertTrue(
        atDecision.arbitration().decisions().stream()
            .anyMatch(d ->
                d.profileId().equals(SyntheticCrossStrategyProvider.PROFILE_ID)
                    && d.status() == ArbitrationStatus.REJECTED_PRIORITY));

    var tie =
        P3ReplayHarness.replay(
            "bars.csv",
            Instant.parse("2026-03-09T14:05:00Z"),
            Map.of(),
            Map.of(),
            List.of(new SyntheticCrossStrategyProvider("21499.50", 50)),
            List.of(PROFILE, SyntheticCrossStrategyProvider.PROFILE_ID));
    var tieDecision = at(tie, Instant.parse("2026-03-09T14:00:00Z"));
    assertEquals(1, tieDecision.arbitration().selected().size());
    assertEquals(
        SyntheticCrossStrategyProvider.PROFILE_ID,
        tieDecision.arbitration().selected().getFirst().profileId());
  }

  @Test
  void reversedProviderRegistrationOrderProducesSamePlanAndReplayOutcomes() {
    Instant end = Instant.parse("2026-03-09T14:05:00Z");
    var enabled = List.of(PROFILE, SyntheticCrossStrategyProvider.PROFILE_ID);
    var forwardCalendar = P3ReplayHarness.calendar();
    var forward =
        P3ReplayHarness.replayWithStrategyFactories(
            "bars.csv",
            end,
            List.of(
                new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), forwardCalendar),
                new SyntheticCrossStrategyProvider("21499.50", 50)),
            enabled);
    var reversedCalendar = P3ReplayHarness.calendar();
    var reversed =
        P3ReplayHarness.replayWithStrategyFactories(
            "bars.csv",
            end,
            List.of(
                new SyntheticCrossStrategyProvider("21499.50", 50),
                new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), reversedCalendar)),
            enabled);
    assertEquals(forward, reversed);
    assertTrue(forward.size() > 0);
    assertEquals(
        List.of(SyntheticCrossStrategyProvider.PROFILE_ID, PROFILE),
        forward.getFirst().evaluations().stream().map(ProfileEvaluation::profileId).toList());
  }

  @Test
  void bothEnabledOpposingDirectionsRejectBoth() {
    Instant previous = Instant.parse("2026-03-09T13:59:00Z");
    var batches =
        P3ReplayHarness.replay(
            "bars-mirror.csv",
            Instant.parse("2026-03-09T14:05:00Z"),
            Map.of(previous, bar -> withClose(bar, "21500.25", "21500.25")),
            Map.of(),
            List.of(new SyntheticCrossStrategyProvider("21500.50", 50)),
            List.of(PROFILE, SyntheticCrossStrategyProvider.PROFILE_ID));
    var atDecision = at(batches, Instant.parse("2026-03-09T14:00:00Z"));
    assertEquals(2, atDecision.evaluations().size());
    var ttfm =
        atDecision.evaluations().stream()
            .filter(e -> e.profileId().equals(PROFILE))
            .findFirst()
            .orElseThrow()
            .outcome();
    var synthetic =
        atDecision.evaluations().stream()
            .filter(e -> e.profileId().equals(SyntheticCrossStrategyProvider.PROFILE_ID))
            .findFirst()
            .orElseThrow()
            .outcome();
    assertEquals(Direction.SHORT, ttfm.intents().getFirst().direction());
    assertEquals(Direction.LONG, synthetic.intents().getFirst().direction());
    assertEquals(2, atDecision.arbitration().decisions().size());
    assertTrue(
        atDecision.arbitration().decisions().stream()
            .allMatch(d -> d.status() == ArbitrationStatus.REJECTED_OPPOSING_BATCH));
    assertTrue(atDecision.arbitration().selected().isEmpty());
  }

  @Test
  void secondProviderIsIsolatedToProviderAndFixturesWithoutKernelChange() throws Exception {
    String providerSource =
        java.nio.file.Files.readString(
            java.nio.file.Path.of(
                "src/test/java/com/melg/trading/app/SyntheticCrossStrategyProvider.java"));
    assertTrue(providerSource.contains("implements StrategyProviderFactory"));
    assertTrue(!providerSource.contains("com.melg.trading.analysis"));
    assertTrue(!providerSource.contains("com.melg.trading.strategies"));
    assertTrue(!providerSource.contains("Ttfm"));
    // Kernel and strategy-registry production sources contain no reference to the synthetic
    // extension profile; adding it required only test-scope provider registration and fixtures.
    for (String mainDir :
        List.of(
            "../trading-core/src/main/java",
            "../trading-strategies/src/main/java",
            "../trading-backtesting/src/main/java")) {
      try (var files = java.nio.file.Files.walk(java.nio.file.Path.of(mainDir))) {
        assertTrue(
            files
                .filter(p -> p.toString().endsWith(".java"))
                .noneMatch(p -> {
                  try {
                    return java.nio.file.Files.readString(p).contains("SYNTHETIC_M1_CROSS");
                  } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                  }
                }),
            mainDir);
      }
    }
  }

  private static List<StrategyEvaluationBatch> smallSpringBatch(
      List<StrategyProviderFactory> extraProviders, List<String> enabledProfileIds) {
    var batches = new ArrayList<StrategyEvaluationBatch>();
    TradingSessionCalendar calendar = P3ReplayHarness.calendar();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "testSource", (BarSource) () -> Stream.of(bar("2026-03-09T14:01:00Z", "21499.25")));
      beans.registerSingleton(
          "testDetector", (AnalysisProviderFactory) new TtfmDetectorProvider(calendar));
      beans.registerSingleton(
          "testTtfm",
          (StrategyProviderFactory)
              new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), calendar));
      int index = 0;
      for (var provider : extraProviders) {
        beans.registerSingleton("testExtraStrategy" + index++, provider);
      }
      beans.registerSingleton("testStrategyObserver", (StrategyEvaluationListener) batches::add);
    });
    try (var context =
        application.run(
            "--trading.strategies.enabled-profile-ids=" + String.join(",", enabledProfileIds))) {
      assertTrue(context.isActive());
    }
    return batches;
  }

  private static List<String> logicalTtfm(List<StrategyEvaluationBatch> batches) {
    return batches.stream()
        .map(batch ->
            batch.watermark()
                + "|"
                + batch.evaluations().stream()
                    .filter(e -> e.profileId().equals(PROFILE))
                    .map(ProfileEvaluation::outcome)
                    .toList()
                + "|"
                + batch.arbitration().decisions())
        .toList();
  }

  private static StrategyEvaluationBatch at(
      List<StrategyEvaluationBatch> batches, Instant watermark) {
    return batches.stream()
        .filter(batch -> batch.watermark().equals(watermark))
        .findFirst()
        .orElseThrow();
  }

  private static CandleBar bar(String end, String close) {
    Instant e = Instant.parse(end);
    var c = new BigDecimal(close);
    var high = c.add(new BigDecimal("0.25"));
    var low = c.subtract(new BigDecimal("0.25"));
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        e.minusSeconds(60),
        e,
        e,
        0,
        c,
        high,
        low,
        c,
        1,
        false);
  }
}
