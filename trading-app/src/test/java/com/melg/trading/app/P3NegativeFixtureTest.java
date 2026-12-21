package com.melg.trading.app;

import static com.melg.trading.app.P3ReplayHarness.PROFILE;
import static com.melg.trading.app.P3ReplayHarness.replay;
import static com.melg.trading.app.P3ReplayHarness.withClose;
import static com.melg.trading.app.P3ReplayHarness.withHigh;
import static com.melg.trading.app.P3ReplayHarness.withHighClose;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyState;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** Base-bar (M1) negative fixtures for the P3 TTFM profile. */
class P3NegativeFixtureTest {
  private static final Instant DECISION = Instant.parse("2026-03-09T14:00:00Z");

  @Test
  void loweredMarch6HighRejectsForInsufficientObjectiveRoom() {
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(Instant.parse("2026-03-06T21:40:00Z"), bar -> withHigh(bar, "21503.75"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:05:00Z"), overrides, Map.of());
    var evaluation = at(batches, DECISION);
    assertTrue(evaluation.outcome().intents().isEmpty());
    assertTrue(
        evaluation.outcome().decisions().stream()
            .anyMatch(d ->
                d.outcome().equals("REJECTED")
                    && d.reason().equals("insufficient objective room")));
  }

  @Test
  void triggerTouchBeforeArmingRejectsStaleReuse() {
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(DECISION, bar -> withHigh(bar, "21500.00"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:05:00Z"), overrides, Map.of());
    var evaluation = at(batches, DECISION);
    assertTrue(evaluation.outcome().intents().isEmpty());
    assertTrue(
        evaluation.outcome().decisions().stream()
            .anyMatch(d -> d.reason().equals("stale trigger reuse")));
  }

  @Test
  void triggerTouchAfterArmingDoesNotCancelTheIntention() {
    Instant after = Instant.parse("2026-03-09T14:01:00Z");
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(after, bar -> withHigh(bar, "21500.00"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:03:00Z"), overrides, Map.of());
    assertEquals(1, at(batches, DECISION).outcome().intents().size());
    var later = at(batches, after);
    assertTrue(later.outcome().protectiveRequests().isEmpty());
    assertTrue(later.outcome().intents().isEmpty());
    assertTrue(
        later.outcome().decisions().stream()
            .noneMatch(d -> d.nextState() == StrategyState.CANCEL_PENDING));
  }

  @Test
  void objectiveTouchAfterArmingConsumesTargetAndCancelsPendingEntry() {
    Instant afterArming = Instant.parse("2026-03-09T14:01:00Z");
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(afterArming, bar -> withHigh(bar, "21504.00"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:03:00Z"), overrides, Map.of());
    assertEquals(1, at(batches, DECISION).outcome().intents().size());
    var later = at(batches, afterArming);
    assertTrue(later.outcome().intents().isEmpty());
    assertTrue(
        later.outcome().protectiveRequests().stream()
            .anyMatch(p ->
                p.action() == com.melg.trading.core.strategy.ProtectiveAction.CANCEL_ENTRY
                    && p.reason().equals("objective consumed")),
        later.outcome().protectiveRequests().toString());
    assertTrue(
        later.outcome().decisions().stream()
            .anyMatch(d ->
                d.nextState() == StrategyState.CANCEL_PENDING
                    && d.reason().equals("objective consumed")),
        later.outcome().decisions().toString());
  }

  @Test
  void previousSessionClosingAtItsHighConsumesTheObjective() {
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(
            Instant.parse("2026-03-06T22:00:00Z"),
            bar -> withHighClose(bar, "21504.00", "21504.00"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:05:00Z"), overrides, Map.of());
    var evaluation = at(batches, DECISION);
    assertTrue(evaluation.outcome().intents().isEmpty());
    assertTrue(
        evaluation.outcome().decisions().stream()
            .anyMatch(d -> d.reason().equals("no eligible objective")),
        evaluation.outcome().decisions().toString());
  }

  @Test
  void h1CloseStrictlyThroughDailyEqVoidsBiasAndPreventsEntry() {
    // H1 bucket 07:00-08:00 EDT closes at 12:00Z; force its final M1 close below EQ 21489.
    Map<Instant, UnaryOperator<com.melg.trading.core.CandleBar>> overrides =
        Map.of(
            Instant.parse("2026-03-09T12:00:00Z"), bar -> withClose(bar, "21488.00", "21488.00"));
    var batches = replay("bars.csv", Instant.parse("2026-03-09T14:05:00Z"), overrides, Map.of());
    assertTrue(at(batches, DECISION).outcome().intents().isEmpty());
    var reasons =
        batches.stream()
            .filter(batch -> !batch.watermark().isAfter(DECISION))
            .flatMap(batch -> evaluation(batch).outcome().decisions().stream())
            .map(d -> d.watermark() + ":" + d.outcome() + ":" + d.reason())
            .toList();
    var atNoon =
        evaluation(
            batches.stream()
                .filter(batch -> batch.watermark().equals(Instant.parse("2026-03-09T12:00:00Z")))
                .findFirst()
                .orElseThrow());
    assertTrue(
        reasons.stream().anyMatch(r -> r.endsWith(":bias invalidated")),
        reasons + " | noon evidence=" + atNoon.outcome().evidence());
  }

  @Test
  void prefixInvarianceAndRepeatabilityHoldAcrossIndependentReplays() {
    Instant end = Instant.parse("2026-03-09T14:05:00Z");
    Instant future = Instant.parse("2026-03-09T14:03:00Z");
    var first = replay("bars.csv", end);
    var second = replay("bars.csv", end);
    var perturbed =
        replay("bars.csv", end, Map.of(future, bar -> withHigh(bar, "21510.00")), Map.of());
    var firstPrefix = first.stream().filter(b -> !b.watermark().isAfter(DECISION)).toList();
    var secondPrefix = second.stream().filter(b -> !b.watermark().isAfter(DECISION)).toList();
    var perturbedPrefix = perturbed.stream().filter(b -> !b.watermark().isAfter(DECISION)).toList();
    assertEquals(logical(firstPrefix), logical(secondPrefix));
    assertEquals(logical(firstPrefix), logical(perturbedPrefix));
    assertEquals(
        logical(firstPrefix),
        logical(first.stream().filter(b -> !b.watermark().isAfter(DECISION)).toList()));
  }

  private static List<String> logical(List<StrategyEvaluationBatch> batches) {
    List<String> lines = new ArrayList<>();
    for (var batch : batches) {
      ProfileEvaluation evaluation = evaluation(batch);
      lines.add(
          batch.watermark()
              + "|"
              + evaluation.outcome().decisions()
              + "|"
              + evaluation.outcome().intents()
              + "|"
              + evaluation.outcome().protectiveRequests());
    }
    return lines;
  }

  private static ProfileEvaluation at(List<StrategyEvaluationBatch> batches, Instant watermark) {
    return batches.stream()
        .filter(batch -> batch.watermark().equals(watermark))
        .findFirst()
        .map(P3NegativeFixtureTest::evaluation)
        .orElseThrow();
  }

  private static ProfileEvaluation evaluation(StrategyEvaluationBatch batch) {
    return batch.evaluations().stream()
        .filter(e -> e.profileId().equals(PROFILE))
        .findFirst()
        .orElseThrow();
  }
}
