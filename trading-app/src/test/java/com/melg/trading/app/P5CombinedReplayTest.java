package com.melg.trading.app;

import static com.melg.trading.app.P5CombinedReplayFixture.BOTH;
import static com.melg.trading.app.P5CombinedReplayFixture.CONFLICT;
import static com.melg.trading.app.P5CombinedReplayFixture.JADECAP;
import static com.melg.trading.app.P5CombinedReplayFixture.P4;
import static com.melg.trading.app.P5CombinedReplayFixture.TTFM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
    var reversed = fixture.replay("both-reversed", original, BOTH, true, false);
    assertSameReplay(combined, reversed);
    assertReversedCompositionInputOrder(combined, reversed);
    assertEquals(Map.of(TTFM, 50, JADECAP, 60), combined.priorities());
    assertFalse(baseline.priorities().containsKey(JADECAP));
    assertEquals(1, baseline.batch().evaluations().size());
    assertEquals(2, combined.batch().evaluations().size());
    assertEquals(ttfmEvaluation(baseline.batch()), ttfmEvaluation(combined.batch()));
    assertEquals(ArbitrationStatus.SELECTED, status(combined, TTFM));
    assertEquals(ArbitrationStatus.REJECTED_PRIORITY, status(combined, JADECAP));
    assertStableUnderReversedCandidates(combined, Set.of());
    assertRejectedWithoutOrder(combined, JADECAP, "lower priority", "REJECTED_PRIORITY");
    assertTrue(
        P6Csv.read(combined.directory().resolve("orders.csv")).stream()
            .anyMatch(row -> row.get("intent_id").equals(intentId(combined, TTFM))));
    assertListenerEvidenceResolves(combined);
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
    var reversed = fixture.replay("opposing-reversed", bars, BOTH, true, false);
    assertSameReplay(combined, reversed);
    assertReversedCompositionInputOrder(combined, reversed);
    assertEquals(ArbitrationStatus.REJECTED_OPPOSING_BATCH, status(combined, TTFM));
    assertEquals(ArbitrationStatus.REJECTED_OPPOSING_BATCH, status(combined, JADECAP));
    assertRejectedWithoutOrder(
        combined, TTFM, "opposing eligible entries", "REJECTED_OPPOSING_BATCH");
    assertRejectedWithoutOrder(
        combined, JADECAP, "opposing eligible entries", "REJECTED_OPPOSING_BATCH");
    assertListenerEvidenceResolves(combined);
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
    var occupiedReversed = combinedFixture.replay("occupied-reversed", bars, BOTH, true, false);
    assertSameReplay(occupied, occupiedReversed);
    assertReversedCompositionInputOrder(occupied, occupiedReversed);
    assertEquals(Map.of(TTFM, 50, JADECAP, 60), occupied.priorities());
    assertEquals(ArbitrationStatus.REJECTED_EXPOSURE, status(occupied, TTFM));
    assertRejectedWithoutOrder(
        occupied, TTFM, "existing pending or open exposure", "REJECTED_EXPOSURE");
    var occupiedFills = P6Csv.read(occupied.directory().resolve("fills.csv"));
    assertTrue(occupiedFills.stream().anyMatch(row -> row.get("profile_id").equals(JADECAP)));
    assertTrue(
        P6Csv.read(occupied.directory().resolve("orders.csv")).stream()
            .anyMatch(row -> row.get("profile_id").equals(JADECAP)));
    P6ArtifactLineageTest.assertLineage(occupied.directory(), occupied.evidence());
    assertListenerEvidenceResolves(occupied);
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

  private static void assertRejectedWithoutOrder(
      Combined result, String profile, String expectedReason, String expectedStatus)
      throws IOException {
    String intentId = intentId(result, profile);
    var rejected =
        P6Csv.read(result.directory().resolve("rejected-signals.csv")).stream()
            .filter(row -> row.get("intent_id").equals(intentId))
            .toList();
    assertEquals(1, rejected.size(), profile);
    assertEquals("ARBITRATION", rejected.getFirst().get("stage"), profile);
    assertTrue(rejected.getFirst().get("reason").contains(expectedReason), rejected.toString());
    var signal =
        P6Csv.read(result.directory().resolve("signals.csv")).stream()
            .filter(row -> row.get("intent_id").equals(intentId))
            .toList();
    assertEquals(1, signal.size(), profile);
    assertEquals(expectedStatus, signal.getFirst().get("arbitration_status"), profile);
    assertTrue(signal.getFirst().get("order_id").isBlank(), signal.toString());
    assertTrue(signal.getFirst().get("risk_decision_id").isBlank(), signal.toString());
    assertTrue(
        P6Csv.read(result.directory().resolve("orders.csv")).stream()
            .noneMatch(row -> row.get("intent_id").equals(intentId)),
        profile);
  }

  private static String intentId(Combined result, String profile) {
    return result.batch().evaluations().stream()
        .filter(evaluation -> evaluation.profileId().equals(profile))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Missing evaluation " + profile))
        .outcome()
        .intents()
        .getFirst()
        .intentId();
  }

  private static void assertListenerEvidenceResolves(Combined result) {
    var evidenceById =
        result.evidence().stream()
            .collect(
                java.util.stream.Collectors.groupingBy(
                    com.melg.trading.core.analysis.EvidenceResult::evidenceId));
    for (var evaluation : result.batch().evaluations()) {
      for (var intent : evaluation.outcome().intents()) {
        for (String evidenceId : intent.evidenceIds()) {
          var matches = evidenceById.getOrDefault(evidenceId, java.util.List.of());
          assertFalse(matches.isEmpty(), "Missing listener evidence " + evidenceId);
          assertTrue(
              matches.stream().anyMatch(item -> !item.sourceBars().isEmpty()),
              "Listener evidence has no source bars: " + evidenceId);
        }
      }
    }
  }

  private static void assertSameReplay(Combined expected, Combined actual) throws IOException {
    assertEquals(expected.bindings(), actual.bindings());
    assertEquals(expected.priorities(), actual.priorities());
    assertEquals(expected.evidence(), actual.evidence());
    assertEquals(expected.batch(), actual.batch());
    for (String artifact :
        java.util.List.of(
            "run-manifest.json",
            "signals.csv",
            "rejected-signals.csv",
            "orders.csv",
            "fills.csv",
            "trades.csv",
            "equity-curve.csv",
            "events.jsonl",
            "backtest-results.json")) {
      assertEquals(
          -1,
          Files.mismatch(
              expected.directory().resolve(artifact), actual.directory().resolve(artifact)),
          artifact);
    }
  }

  private static void assertReversedCompositionInputOrder(Combined forward, Combined reversed) {
    // Forward relies on production auto-install: only JadeCap is explicitly registered and
    // InstalledProviders appends TTFM. Reversed explicitly registers TTFM so the captured
    // registered input order is reversed; the effective orders are exact reverses.
    assertEquals(
        java.util.List.of(com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.PROVIDER_ID),
        forward.registeredAnalysisOrder());
    assertEquals(
        java.util.List.of(
            com.melg.trading.analysis.ttfm.TtfmDetectorProvider.PROVIDER_ID,
            com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.PROVIDER_ID),
        reversed.registeredAnalysisOrder());
    assertEquals(
        java.util.List.of(
            com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.PROVIDER_ID,
            com.melg.trading.analysis.ttfm.TtfmDetectorProvider.PROVIDER_ID),
        forward.effectiveAnalysisOrder());
    assertEquals(
        java.util.List.of(
            com.melg.trading.analysis.ttfm.TtfmDetectorProvider.PROVIDER_ID,
            com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider.PROVIDER_ID),
        reversed.effectiveAnalysisOrder());
    assertEquals(java.util.List.of(JADECAP), forward.registeredStrategyOrder());
    assertEquals(java.util.List.of(TTFM, JADECAP), reversed.registeredStrategyOrder());
    assertEquals(java.util.List.of(JADECAP, TTFM), forward.effectiveStrategyOrder());
    assertEquals(java.util.List.of(TTFM, JADECAP), reversed.effectiveStrategyOrder());
    assertNotEquals(forward.registeredAnalysisOrder(), reversed.registeredAnalysisOrder());
    assertEquals(forward.effectiveAnalysisOrder().reversed(), reversed.effectiveAnalysisOrder());
    assertEquals(forward.effectiveStrategyOrder().reversed(), reversed.effectiveStrategyOrder());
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
