package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Observes the actual listener/execution/analysis/strategy phase order in composed replay. */
class P6PhaseOrderTest {
  private static final Instant FILL_WATERMARK = Instant.parse("2026-03-09T14:01:00Z");
  @TempDir Path temporary;

  @Test
  void observerPrecedesExecutionAndAnalysisStrategyFollowFeedback() throws Exception {
    Path parent = Files.createDirectories(temporary.resolve("phase-order"));
    var trace = new ArrayList<String>();
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "p6PhaseSnapshotObserver",
          (MarketSnapshotListener)
              snapshot -> {
                if (snapshot.watermark().equals(FILL_WATERMARK)) {
                  trace.add("observer");
                }
              });
      beans.registerSingleton(
          "p6PhaseAnalysisObserver",
          (AnalysisBatchListener)
              batch -> {
                if (batch.snapshot().watermark().equals(FILL_WATERMARK)) {
                  trace.add("analysis");
                }
              });
      beans.registerSingleton(
          "p6PhaseStrategyObserver",
          (StrategyEvaluationListener)
              batch -> {
                if (batch.watermark().equals(FILL_WATERMARK)) {
                  trace.add("strategy");
                }
              });
    });
    try (var context = app.run(P4FixtureReplayTest.p4Args(parent, "2026-03-09T14:02:00Z"))) {
      assertTrue(context.isActive());
    }

    assertEquals(List.of("observer", "analysis", "strategy"), trace);
    List<JsonNode> fillWatermarkEvents =
        Files.readAllLines(parent.resolve("run-0001/events.jsonl")).stream()
            .map(line -> JsonMapper.builder().build().readTree(line))
            .filter(event -> event.get("watermarkUtc").asString().equals(FILL_WATERMARK.toString()))
            .toList();
    int entryFilled = indexOfType(fillWatermarkEvents, "ENTRY_FILLED");
    int feedback = indexOfType(fillWatermarkEvents, "EXECUTION_FEEDBACK");
    int strategyDecision = indexOfType(fillWatermarkEvents, "STRATEGY_DECISION");
    int equityMark = indexOfType(fillWatermarkEvents, "EQUITY_MARK");
    assertTrue(entryFilled >= 0 && entryFilled < feedback, fillWatermarkEvents.toString());
    assertTrue(feedback < strategyDecision, fillWatermarkEvents.toString());
    assertTrue(strategyDecision < equityMark, fillWatermarkEvents.toString());
    assertTrue(
        fillWatermarkEvents.stream()
            .anyMatch(event ->
                event.get("type").asString().equals("STRATEGY_DECISION")
                    && event.get("detail").asString().contains("FILL_RECORDED")),
        fillWatermarkEvents.toString());
  }

  private static int indexOfType(List<JsonNode> events, String type) {
    for (int index = 0; index < events.size(); index++) {
      if (events.get(index).get("type").asString().equals(type)) {
        return index;
      }
    }
    return -1;
  }
}
