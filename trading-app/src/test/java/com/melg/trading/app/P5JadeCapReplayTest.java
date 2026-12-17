package com.melg.trading.app;

import static com.melg.trading.app.P5ReplayFixture.SETUP;
import static com.melg.trading.app.P5ReplayFixture.at;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class P5JadeCapReplayTest {
  private static final String JADECAP = JadeCapProfileConfig.PROFILE_ID;
  @TempDir Path temporary;

  @Test
  void producesMirroredKnownAnswerIntentFillAndNextMinuteExit() throws Exception {
    var rows = P5ReplayFixture.qualified();
    rows.put(SETUP + 2, "100,101,99.75,100");
    rows.put(SETUP + 3, "100,101,97,100");
    for (boolean mirror : new boolean[] {false, true}) {
      var replay = replay("mirror-" + mirror, SETUP + 8, mirror, rows, 0);
      var evidence = replay.evidence().getFirst();
      assertEquals(mirror ? "99.875" : "100.125", evidence.attributes().get("eq"));
      assertEquals("12", evidence.attributes().get("lookback"));
      assertEquals(13, evidence.sourceBars().size());
      assertEquals(at(SETUP), evidence.availableAt());
      assertEquals(at(0), evidence.sourceBars().getFirst().start());
      var intent =
          replay.signals().getFirst().evaluations().getFirst().outcome().intents().getFirst();
      assertEquals(mirror ? "SHORT" : "LONG", intent.direction().name());
      assertEquals("RESTING_LIMIT", intent.entryPolicy());
      assertEquals(0, intent.entryPrice().compareTo(new BigDecimal("100")));
      assertEquals(new BigDecimal(mirror ? "103.25" : "96.75"), intent.stopPrice());
      assertEquals(new BigDecimal(mirror ? "90.25" : "109.75"), intent.targetPrice());
      assertEquals(at(SETUP), intent.availableAt());
      // This short fixture closes before the H1 window ends; its last M5 opportunity is :05.
      assertEquals(at(SETUP + 5), intent.expiresAt());
      assertEquals(
          1, json(replay.directory(), "backtest-results.json").get("closedTradeCount").asInt());
      assertEquals(3, Files.readAllLines(replay.directory().resolve("fills.csv")).size());
      String fills = Files.readString(replay.directory().resolve("fills.csv"));
      assertTrue(fills.contains(at(SETUP + 2).toString()), fills);
      assertTrue(fills.contains(at(SETUP + 4).toString()), fills);
      assertTrue(events(replay).contains("PARENT_EXTREME_TOUCHED"));
      assertTrue(
          json(replay.directory(), "run-manifest.json")
              .get("capabilityBindings")
              .has(JadeCapAnalysisProvider.LOCATION_EQ.value()));
    }
  }

  @Test
  void preservesEqualTouchExpiryAndCalendarHoldingExits() throws Exception {
    var rows = P5ReplayFixture.qualified();
    var unfilled = replay("expiry", SETUP + 150, false, rows, 0);
    assertEquals(1, Files.readAllLines(unfilled.directory().resolve("fills.csv")).size());
    assertTrue(events(unfilled).contains("ENTRY_WINDOW_EXPIRED"));
    rows.put(SETUP + 2, "100,100,99.75,100");
    var held = replay("holding", SETUP + 150, false, rows, 0);
    assertTrue(events(held).contains("TWO_H1_INTERVALS_ELAPSED"));
    assertTrue(
        Files.readString(held.directory().resolve("fills.csv"))
            .contains(at(SETUP + 121).toString()));
    var early = replay("early", SETUP + 17, false, rows, 0);
    assertTrue(events(early).contains("SESSION_FLATTEN"));
    assertTrue(
        Files.readString(early.directory().resolve("fills.csv"))
            .contains(at(SETUP + 16).toString()));
    assertTrue(json(early.directory(), "backtest-results.json").get("openPosition").isNull());
  }

  @Test
  void requestsAtTheLastActionableCloseAndFlattensAtTheFinalReopen() throws Exception {
    var rows = P5ReplayFixture.qualified();
    rows.put(SETUP + 2, "100,100,99.75,100");
    int breakStart = SETUP + 30;
    int reopen = breakStart + 15;
    var fixture =
        P5ReplayFixture.writeWithFinalSegment(temporary, breakStart, reopen, reopen + 1, rows);
    var replay = replay(temporary, fixture, 0);
    var intent =
        replay.signals().getFirst().evaluations().getFirst().outcome().intents().getFirst();
    assertEquals(at(breakStart), intent.expiresAt());
    var trace =
        events(replay)
            .lines()
            .filter(line -> line.contains("\"type\":\"EXIT_REQUESTED\""))
            .toList();
    assertEquals(1, trace.size());
    assertTrue(trace.getFirst().contains(at(breakStart).toString()), trace.toString());
    assertTrue(trace.getFirst().contains("SESSION_FLATTEN"), trace.toString());
    var fills = Files.readAllLines(replay.directory().resolve("fills.csv"));
    assertEquals(3, fills.size());
    String exit = fills.getLast();
    assertTrue(exit.contains(at(reopen).toString()), exit);
    assertTrue(exit.contains(at(reopen + 1).toString()), exit);
    assertEquals(
        1, json(replay.directory(), "backtest-results.json").get("closedTradeCount").asInt());
    assertTrue(json(replay.directory(), "backtest-results.json").get("openPosition").isNull());
  }

  @Test
  void namesStrictClosureAndLocationRejectionsAndFailsOnMissingActiveMinute() throws Exception {
    var strictRows = P5ReplayFixture.qualified();
    strictRows.put(SETUP, "100,103.25,100,100");
    var strict = replay("strict-close", SETUP + 8, false, strictRows, 0);
    assertTrue(strict.signals().isEmpty());
    assertTrue(events(strict).contains("OUTSIDE_CLOSURE_NOT_QUALIFIED"));
    var history = replay("not-enough-history", SETUP + 8, false, P5ReplayFixture.qualified(), 120);
    assertTrue(history.signals().isEmpty());
    assertTrue(events(history).contains("LOCATION_HISTORY_UNAVAILABLE"));
    var offLocation = P5ReplayFixture.qualified();
    offLocation.put(65, "100,100,96.75,100");
    var location = replay("off-location", SETUP + 8, false, offLocation, 0);
    assertTrue(location.signals().isEmpty());
    assertTrue(events(location).contains("LOCATION_NOT_AT_EXTREME"));
    var missing = P5ReplayFixture.qualified();
    missing.put(121, null);
    var broken = P5ReplayFixture.write(temporary.resolve("gap"), SETUP + 8, false, missing);
    Path parent = Files.createDirectory(temporary.resolve("gap-results"));
    assertThrows(
        RuntimeException.class,
        () -> TradingApplication.application().run(broken.arguments(parent, JADECAP, 0)));
    var failed = json(parent.resolve("run-0001"), "run-manifest.json");
    assertEquals("FAILED", failed.get("status").asString());
    assertTrue(failed.toString().contains("Missing scheduled minute"));
    assertFalse(Files.exists(parent.resolve("run-0001/signals.csv")));
  }

  @Test
  void hashesEffectiveLookbackAndPreservesEarlierDecisionWhenFutureChanges() throws Exception {
    var baseline = replay("baseline", SETUP + 18, false, P5ReplayFixture.qualified(), 0);
    var changedRows = P5ReplayFixture.qualified();
    changedRows.put(SETUP + 4, "100,103,100,102");
    var future = replay("future", SETUP + 18, false, changedRows, 0);
    var alternate =
        replay(
            "alternate",
            SETUP + 18,
            false,
            P5ReplayFixture.qualified(),
            0,
            "--" + JadeCapInstallation.LOOKBACK_PROPERTY + "=11");
    assertEquals(baseline.signals().getFirst(), future.signals().getFirst());
    assertEquals(baseline.evidence().getFirst(), future.evidence().getFirst());
    var manifest = json(baseline.directory(), "run-manifest.json");
    assertEquals(JADECAP, manifest.get("enabledProfileIds").get(0).asString());
    assertEquals(StrategyApi.CURRENT, manifest.get("strategyApiVersions").get(0).asString());
    assertEquals(AnalysisApi.CURRENT, manifest.get("providerApiVersions").get(0).asString());
    for (var capability :
        java.util.List.of(JadeCapAnalysisProvider.OUTSIDE, JadeCapAnalysisProvider.LOCATION_EQ)) {
      assertEquals(
          JadeCapAnalysisProvider.PROVIDER_ID,
          manifest.get("capabilityBindings").get(capability.value()).asString());
    }
    assertTrue(
        manifest
            .get("semanticConfiguration")
            .asString()
            .contains(JadeCapInstallation.LOOKBACK_PROPERTY + "=12"));
    assertNotEquals(
        manifest.get("configurationSha256"),
        json(alternate.directory(), "run-manifest.json").get("configurationSha256"));
    assertEquals("11", alternate.evidence().getFirst().attributes().get("lookback"));
  }

  private Replay replay(
      String name, int end, boolean mirror, Map<Integer, String> rows, int start, String... options)
      throws IOException {
    Path directory = temporary.resolve(name);
    var fixture = P5ReplayFixture.write(directory, end, mirror, rows);
    return replay(directory, fixture, start, options);
  }

  private static Replay replay(
      Path directory, P5ReplayFixture fixture, int start, String... options) {
    var signals = new ArrayList<StrategyEvaluationBatch>();
    var evidence = new ArrayList<EvidenceResult>();
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      StrategyEvaluationListener strategyObserver =
          batch -> {
            if (!batch.arbitration().decisions().isEmpty()) {
              signals.add(batch);
            }
          };
      AnalysisBatchListener analysisObserver =
          batch ->
              batch.evidence().stream()
                  .filter(item -> item.capabilityId().equals(JadeCapAnalysisProvider.LOCATION_EQ))
                  .forEach(evidence::add);
      context.getBeanFactory().registerSingleton("p5StrategyObserver", strategyObserver);
      context.getBeanFactory().registerSingleton("p5AnalysisObserver", analysisObserver);
    });
    try (var context = app.run(fixture.arguments(directory, JADECAP, start, options))) {
      var plan = context.getBean(StrategyPlan.class);
      assertEquals(1, plan.strategies().size());
      assertEquals(2, plan.capabilityBindings().size());
    }
    return new Replay(directory.resolve("run-0001"), signals, evidence);
  }

  private static JsonNode json(Path directory, String name) throws IOException {
    return JsonMapper.builder().build().readTree(Files.readString(directory.resolve(name)));
  }

  private static String events(Replay run) throws IOException {
    return Files.readString(run.directory().resolve("events.jsonl"));
  }

  private record Replay(
      Path directory,
      java.util.List<StrategyEvaluationBatch> signals,
      java.util.List<EvidenceResult> evidence) {}
}
