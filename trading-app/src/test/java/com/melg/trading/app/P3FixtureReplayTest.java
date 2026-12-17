package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradeIntent;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end known-answer replay of the MNQ-P3-SYNTHETIC-v1 fixture through P1/P2/P3. */
class P3FixtureReplayTest {
  private static final Path FIXTURE =
      Path.of("../data/synthetic/p3-ttfm").toAbsolutePath().normalize();
  private static final String PROFILE = TtfmProfileConfig.PROFILE_ID;

  @TempDir Path results;

  @Test
  void replaysBullishFixtureToKnownAnswerLongIntention() {
    List<StrategyEvaluationBatch> batches = replay("bars.csv", 60);
    StrategyEvaluationBatch decision =
        batches.stream()
            .filter(batch -> batch.watermark().equals(Instant.parse("2026-03-09T14:00:00Z")))
            .findFirst()
            .orElseThrow();
    ProfileEvaluation evaluation = evaluation(decision);
    List<TradeIntent> intents = evaluation.outcome().intents();
    assertEquals(1, intents.size());
    TradeIntent intent = intents.getFirst();
    assertEquals(Direction.LONG, intent.direction());
    assertEquals(new BigDecimal("21500.00"), intent.entryPrice());
    assertEquals(new BigDecimal("21498.00"), intent.stopPrice());
    assertEquals(new BigDecimal("21504.00"), intent.targetPrice());
    assertEquals(Instant.parse("2026-03-09T14:00:00Z"), intent.availableAt());
    assertEquals(Instant.parse("2026-03-09T18:00:00Z"), intent.expiresAt());
    assertEquals(
        List.of("21504.00"),
        evaluation.outcome().decisions().stream()
            .filter(d -> d.outcome().equals("INTENT_ARMED"))
            .map(d -> "21504.00")
            .toList());
    List<String> armedStates =
        evaluation.outcome().decisions().stream()
            .filter(d -> d.watermark().equals(Instant.parse("2026-03-09T14:00:00Z")))
            .map(d -> d.nextState().name())
            .toList();
    assertEquals(
        List.of("WICK_CONFIRMED", "PROFILE_MONITORING", "CONTINUATION_CONFIRMED", "ENTRY_ARMED"),
        armedStates);
    assertTrue(
        evaluation.outcome().evidence().stream()
            .anyMatch(e ->
                e.classification() == com.melg.trading.core.strategy.EvidenceClassification.MATCH
                    && e.availableAt().equals(Instant.parse("2026-03-09T13:45:00Z"))));
  }

  @Test
  void replaysMirrorFixtureToShortIntention() {
    List<StrategyEvaluationBatch> batches = replay("bars-mirror.csv", 60);
    StrategyEvaluationBatch decision =
        batches.stream()
            .filter(batch -> batch.watermark().equals(Instant.parse("2026-03-09T14:00:00Z")))
            .findFirst()
            .orElseThrow();
    List<TradeIntent> intents = evaluation(decision).outcome().intents();
    assertEquals(1, intents.size());
    TradeIntent intent = intents.getFirst();
    assertEquals(Direction.SHORT, intent.direction());
    assertEquals(new BigDecimal("21500.00"), intent.entryPrice());
    assertEquals(new BigDecimal("21502.00"), intent.stopPrice());
    assertEquals(new BigDecimal("21496.00"), intent.targetPrice());
  }

  private List<StrategyEvaluationBatch> replay(String csvName, int endMinutesAfterDecision) {
    var batches = new ArrayList<StrategyEvaluationBatch>();
    TradingSessionCalendar calendar =
        new P3FixtureSessionCalendar(FIXTURE.resolve("calendar.yaml"));
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "testDetectorProvider", (AnalysisProviderFactory) new TtfmDetectorProvider(calendar));
      beans.registerSingleton(
          "testTtfmProvider",
          (StrategyProviderFactory)
              new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), calendar));
      StrategyEvaluationListener observer = batches::add;
      beans.registerSingleton("testStrategyObserver", observer);
    });
    String end =
        Instant.parse("2026-03-09T14:00:00Z").plusSeconds(endMinutesAfterDecision * 60L).toString();
    try (var context =
        application.run(
            "--trading.market-data.start=2026-02-01T23:00:00Z",
            "--trading.market-data.end=" + end,
            "--trading.market-data.csv-path=" + FIXTURE.resolve(csvName),
            "--trading.market-data.instrument-metadata-path=" + FIXTURE.resolve("instruments.yaml"),
            "--trading.market-data.calendar-path=" + FIXTURE.resolve("calendar.yaml"),
            "--trading.market-data.contract-id=MNQ-SYNTHETIC",
            "--trading.market-data.timeframes=1m,15m,1h,4h,1d",
            "--trading.market-data.calendar-revision=MNQ-P3-SYNTHETIC-v1",
            "--trading.market-data.results-directory=" + results,
            "--trading.strategies.enabled-profile-ids=" + PROFILE)) {
      assertTrue(context.isActive());
    }
    assertNotNull(batches);
    return batches;
  }

  private static ProfileEvaluation evaluation(StrategyEvaluationBatch batch) {
    return batch.evaluations().stream()
        .filter(e -> e.profileId().equals(PROFILE))
        .findFirst()
        .orElseThrow();
  }
}
