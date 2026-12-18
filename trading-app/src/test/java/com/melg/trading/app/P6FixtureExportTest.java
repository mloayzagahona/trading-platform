package com.melg.trading.app;

import static com.melg.trading.app.P5ReplayFixture.SETUP;
import static com.melg.trading.app.P5ReplayFixture.at;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** Deterministic test-side export command for the packaged JadeCap known-answer fixture. */
class P6FixtureExportTest {
  @TempDir Path temporary;

  @Test
  void exportsIdenticalBytesAndReplaysTheExistingBullishKnownAnswer() throws Exception {
    Path first = Files.createDirectory(temporary.resolve("first"));
    Path second = Files.createDirectory(temporary.resolve("second"));
    var firstExport = P6FixtureExporter.export(first);
    P6FixtureExporter.export(second);
    assertSameExportFiles(first, second);

    String output = System.getProperty("p6.fixture.output");
    if (output != null && !output.isBlank()) {
      Path destination = Path.of(output);
      P6FixtureExporter.export(destination);
      assertSameExportFiles(first, destination);
    }

    var replay = replay(firstExport);
    assertEquals(1, replay.evidence().size());
    var evidence = replay.evidence().getFirst();
    assertEquals("100.125", evidence.attributes().get("eq"));
    assertEquals("12", evidence.attributes().get("lookback"));
    assertEquals(13, evidence.sourceBars().size());
    assertEquals(at(SETUP), evidence.availableAt());
    assertEquals(1, replay.signals().size());
    var intent =
        replay.signals().getFirst().evaluations().getFirst().outcome().intents().getFirst();
    assertEquals("LONG", intent.direction().name());
    assertEquals("RESTING_LIMIT", intent.entryPolicy());
    assertEquals(0, intent.entryPrice().compareTo(new BigDecimal("100")));
    assertEquals(new BigDecimal("96.75"), intent.stopPrice());
    assertEquals(new BigDecimal("109.75"), intent.targetPrice());
    assertEquals(at(SETUP), intent.availableAt());
    assertEquals(at(SETUP + 5), intent.expiresAt());
    Path run = replay.results().resolve("run-0001");
    assertEquals(1, result(run).get("closedTradeCount").asInt());
    var fills = P6Csv.read(run.resolve("fills.csv"));
    assertEquals(2, fills.size());
    assertEquals(List.of("ENTRY", "EXIT"), fills.stream().map(row -> row.get("role")).toList());
    assertEquals(
        List.of("100.00", "99.75"), fills.stream().map(row -> row.get("fill_price")).toList());
    assertEquals(
        List.of(at(SETUP + 2).toString(), at(SETUP + 4).toString()),
        fills.stream().map(row -> row.get("watermark_utc")).toList());
    var trades = P6Csv.read(run.resolve("trades.csv"));
    assertEquals(1, trades.size());
    assertEquals("100.00", trades.getFirst().get("entry_price"));
    assertEquals("99.75", trades.getFirst().get("exit_price"));
    assertEquals("-1.80", trades.getFirst().get("net_pnl"));
    assertEquals("MANAGEMENT_EXIT", trades.getFirst().get("exit_reason"));
    var events =
        Files.readAllLines(run.resolve("events.jsonl")).stream().map(line -> json(line)).toList();
    assertTrue(
        events.stream()
            .anyMatch(event ->
                "TARGET_MODIFIED".equals(event.get("type").asString())
                    && "109.75".equals(event.get("detail").asString())));
    assertTrue(
        events.stream()
            .anyMatch(event ->
                "STRATEGY_DECISION".equals(event.get("type").asString())
                    && event.get("detail").asString().contains("PARENT_EXTREME_TOUCHED")));
    assertTrue(
        events.stream()
            .anyMatch(event ->
                "EXIT_REQUESTED".equals(event.get("type").asString())
                    && event.get("detail").asString().contains("MANAGEMENT_EXIT")));
    assertTrue(result(run).get("canonicalHash").asString().matches("[0-9a-f]{64}"));
  }

  private static tools.jackson.databind.JsonNode json(String line) {
    return JsonMapper.builder().build().readTree(line);
  }

  private static void assertSameExportFiles(Path expected, Path actual) throws IOException {
    var expectedFiles = P6FixtureExporter.readExport(expected);
    var actualFiles = P6FixtureExporter.readExport(actual);
    assertEquals(expectedFiles.keySet(), actualFiles.keySet());
    for (String name : expectedFiles.keySet()) {
      org.junit.jupiter.api.Assertions.assertArrayEquals(
          expectedFiles.get(name), actualFiles.get(name), name);
    }
  }

  private Replay replay(P6FixtureExporter.Export export) throws IOException {
    Path results = Files.createDirectories(temporary.resolve("replay-results"));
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
      context.getBeanFactory().registerSingleton("p6ExportStrategyObserver", strategyObserver);
      context.getBeanFactory().registerSingleton("p6ExportAnalysisObserver", analysisObserver);
    });
    String[] args =
        Arrays.stream(export.replay().arguments(results, JadeCapProfileConfig.PROFILE_ID, 0))
            .map(arg ->
                arg.startsWith("--trading.market-data.instrument-metadata-path=")
                    ? "--trading.market-data.instrument-metadata-path=" + export.metadata()
                    : arg)
            .toArray(String[]::new);
    try (var context = app.run(args)) {
      assertTrue(context.isActive());
    }
    return new Replay(results, signals, evidence);
  }

  private static tools.jackson.databind.JsonNode result(Path run) throws IOException {
    return JsonMapper.builder()
        .build()
        .readTree(Files.readString(run.resolve("backtest-results.json")));
  }

  private record Replay(
      Path results,
      java.util.List<StrategyEvaluationBatch> signals,
      java.util.List<EvidenceResult> evidence) {}
}
