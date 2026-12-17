package com.melg.trading.app;

import static com.melg.trading.app.P5CombinedReplayFixture.BOTH;
import static com.melg.trading.app.P5CombinedReplayFixture.CONFLICT;
import static com.melg.trading.app.P5CombinedReplayFixture.JADECAP;
import static com.melg.trading.app.P5CombinedReplayFixture.P4;
import static com.melg.trading.app.P5CombinedReplayFixture.TTFM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.app.P5CombinedReplayFixture.Combined;
import com.melg.trading.core.strategy.ArbitrationCandidate;
import com.melg.trading.core.strategy.ArbitrationRequest;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.strategies.SameWatermarkArbiter;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.jadecap.JadeCapStrategyProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P5CombinedReplayTest {
  @TempDir Path temporary;

  @Test
  void realProfilesShareTheWatermarkAndTtfmRetainsPriority() throws Exception {
    var original = P4.resolve("bars.csv");
    var fixture = new P5CombinedReplayFixture(temporary);
    var baseline = fixture.replay("ttfm-only", original, TTFM, false, false);
    // The production opt-in path omits JadeCap; this run installs its factory but no detector.
    var disabled = fixture.replay("ttfm-with-disabled-jadecap", original, TTFM, false, true);
    assertSameReplay(baseline, disabled);
    var combined = fixture.replay("both", original, BOTH, false, false);
    assertSameReplay(combined, fixture.replay("both-reversed", original, BOTH, true, false));
    assertEquals(Map.of(TTFM, 50, JADECAP, 60), combined.priorities());
    assertFalse(baseline.priorities().containsKey(JADECAP));
    assertEquals(1, baseline.batch().evaluations().size());
    assertEquals(2, combined.batch().evaluations().size());
    assertEquals(ttfmEvaluation(baseline.batch()), ttfmEvaluation(combined.batch()));
    assertEquals(ArbitrationStatus.SELECTED, status(combined, TTFM));
    assertEquals(ArbitrationStatus.REJECTED_PRIORITY, status(combined, JADECAP));
    assertStableUnderReversedCandidates(combined, Set.of());
    assertTrue(
        Files.readString(combined.directory().resolve("rejected-signals.csv")).contains(JADECAP));
  }

  @Test
  void opposingRealProfilesRejectBothAndNeverCreateConflictOrders() throws Exception {
    var fixture = new P5CombinedReplayFixture(temporary);
    Path bars =
        fixture.variant(
            "opposing.csv",
            row -> {
              String timestamp = row.substring(0, row.indexOf(','));
              if (timestamp.compareTo("2026-03-09T12:01:00Z") >= 0
                  && timestamp.compareTo("2026-03-09T13:00:00Z") <= 0) {
                return timestamp + ",21499.75,21499.75,21499.75,21499.75,1";
              }
              return timestamp.equals("2026-03-09T13:05:00Z")
                  ? timestamp + ",21499.00,21500.25,21499.00,21499.00,1"
                  : row;
            });
    var combined = fixture.replay("opposing", bars, BOTH, false, false);
    assertSameReplay(combined, fixture.replay("opposing-reversed", bars, BOTH, true, false));
    assertEquals(ArbitrationStatus.REJECTED_OPPOSING_BATCH, status(combined, TTFM));
    assertEquals(ArbitrationStatus.REJECTED_OPPOSING_BATCH, status(combined, JADECAP));
    assertTrue(
        Files.readAllLines(combined.directory().resolve("orders.csv")).stream()
            .skip(1)
            .noneMatch(row -> row.contains(CONFLICT.toString())));
    assertStableUnderReversedCandidates(combined, Set.of());
  }

  @Test
  void anEarlierJadeCapFillBlocksTtfmAndNeitherEnabledStaysEmpty() throws Exception {
    var combinedFixture = new P5CombinedReplayFixture(temporary);
    Path bars =
        combinedFixture.variant(
            "occupied.csv",
            row -> {
              String timestamp = row.substring(0, row.indexOf(','));
              return switch (timestamp) {
                case "2026-03-06T21:40:00Z" -> timestamp + ",21499.00,21504.50,21499.00,21499.00,1";
                case "2026-03-09T12:59:00Z" -> timestamp + ",21499.00,21499.00,21497.75,21499.00,1";
                case "2026-03-09T13:00:00Z" -> timestamp + ",21499.00,21500.25,21499.00,21500.25,1";
                default -> row;
              };
            });
    var occupied = combinedFixture.replay("occupied", bars, BOTH, false, false);
    assertSameReplay(
        occupied, combinedFixture.replay("occupied-reversed", bars, BOTH, true, false));
    assertEquals(ArbitrationStatus.REJECTED_EXPOSURE, status(occupied, TTFM));
    assertTrue(Files.readString(occupied.directory().resolve("fills.csv")).contains(JADECAP));
    var fixture = P5ReplayFixture.write(temporary.resolve("none"), 60, false, Map.of());
    var snapshots = new AtomicInteger();
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      StrategyEvaluationListener observer =
          batch -> {
            snapshots.incrementAndGet();
            assertTrue(batch.evaluations().isEmpty());
            assertTrue(batch.arbitration().decisions().isEmpty());
          };
      context.getBeanFactory().registerSingleton("p5NeitherEnabledObserver", observer);
    });
    Path parent = Files.createDirectory(temporary.resolve("none-results"));
    try (var context = app.run(fixture.arguments(parent, "", 0))) {
      assertTrue(context.getBean(StrategyPlan.class).capabilityBindings().isEmpty());
      assertTrue(context.getBeansOfType(JadeCapAnalysisProvider.class).isEmpty());
      assertTrue(context.getBeansOfType(JadeCapStrategyProvider.class).isEmpty());
    }
    assertEquals(60, snapshots.get());
    assertEquals(1, Files.readAllLines(parent.resolve("run-0001/orders.csv")).size());
    assertEquals(1, Files.readAllLines(parent.resolve("run-0001/signals.csv")).size());
  }

  private static void assertSameReplay(Combined expected, Combined actual) throws IOException {
    assertEquals(expected.bindings(), actual.bindings());
    assertEquals(expected.priorities(), actual.priorities());
    assertEquals(expected.evidence(), actual.evidence());
    assertEquals(expected.batch(), actual.batch());
    for (String artifact : java.util.List.of("events.jsonl", "backtest-results.json")) {
      assertEquals(
          -1,
          Files.mismatch(
              expected.directory().resolve(artifact), actual.directory().resolve(artifact)),
          artifact);
    }
  }

  private static ArbitrationStatus status(Combined result, String profile) {
    return result.batch().arbitration().decisions().stream()
        .filter(decision -> decision.profileId().equals(profile))
        .findFirst()
        .orElseThrow(
            () -> new AssertionError("Missing " + profile + ": " + result.batch().evaluations()))
        .status();
  }

  private static com.melg.trading.core.strategy.ProfileEvaluation ttfmEvaluation(
      StrategyEvaluationBatch batch) {
    return batch.evaluations().stream()
        .filter(evaluation -> evaluation.profileId().equals(TTFM))
        .findFirst()
        .orElseThrow();
  }

  private static void assertStableUnderReversedCandidates(Combined result, Set<String> exposure) {
    var candidates =
        result.batch().evaluations().stream()
            .flatMap(evaluation ->
                evaluation.outcome().intents().stream()
                    .map(intent ->
                        new ArbitrationCandidate(
                            evaluation.profileId(),
                            result.priorities().get(evaluation.profileId()),
                            intent)))
            .toList();
    assertEquals(
        result.batch().arbitration(),
        new SameWatermarkArbiter()
            .arbitrate(new ArbitrationRequest(CONFLICT, candidates.reversed(), exposure)));
  }
}
