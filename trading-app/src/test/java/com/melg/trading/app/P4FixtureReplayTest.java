package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class P4FixtureReplayTest {
  private static final Path FIXTURE =
      Path.of("../data/synthetic/p4-replay").toAbsolutePath().normalize();
  private static final String PROFILE = "TTFM_2027_POC_FIXED_H4_M15";

  @TempDir Path results;

  @Test
  void replaysKnownAnswerEntryExitCostsMetricsAndReports() throws Exception {
    try (var context =
        TradingApplication.application().run(p4Args(results, "2026-03-09T14:02:00Z"))) {
      assertTrue(context.isActive());
    }
    Path runDir = results.resolve("run-0001");
    assertTrue(Files.isDirectory(runDir));
    assertFalse(Files.exists(results.resolve("manifest.json")));
    for (String file :
        List.of(
            "run-manifest.json",
            "signals.csv",
            "rejected-signals.csv",
            "orders.csv",
            "fills.csv",
            "trades.csv",
            "equity-curve.csv",
            "events.jsonl",
            "backtest-results.json")) {
      assertTrue(Files.exists(runDir.resolve(file)), file);
    }
    String signals = Files.readString(runDir.resolve("signals.csv"));
    assertTrue(signals.contains("TTFM_2027_POC_FIXED_H4_M15"), signals);
    assertTrue(signals.contains("21500.00"), signals);
    assertTrue(signals.contains("21498.00"), signals);
    assertTrue(signals.contains("21504.00"), signals);
    String orders = Files.readString(runDir.resolve("orders.csv"));
    assertTrue(orders.contains("PROTECTIVE_STOP"), orders);
    assertTrue(orders.contains("PROTECTIVE_TARGET"), orders);
    assertTrue(orders.contains("FILLED"), orders);
    String trades = Files.readString(runDir.resolve("trades.csv"));
    assertTrue(trades.contains("21500.25"), trades);
    assertTrue(trades.contains("21498.75"), trades);
    assertTrue(trades.contains("MANAGEMENT_EXIT"), trades);
    assertTrue(trades.contains("-4.30"), trades);
    assertTrue(trades.contains("6.30"), trades);
    JsonNode resultsJson =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("backtest-results.json")));
    assertEquals(1, resultsJson.get("closedTradeCount").asInt());
    assertDecimal(resultsJson.get("netPnl"), "-4.30");
    assertDecimal(resultsJson.get("winRate"), "0.000000");
    assertDecimal(resultsJson.get("profitFactor"), "0.00");
    assertDecimal(resultsJson.get("netExpectancyR"), "-0.682540");
    assertDecimal(resultsJson.get("maxDrawdown"), "4.30");
    assertDecimal(resultsJson.get("maxDrawdownPercent"), "0.0430");
    assertDecimal(resultsJson.get("fees"), "0.80");
    assertDecimal(resultsJson.get("spreadCost"), "0.50");
    assertDecimal(resultsJson.get("slippageCost"), "1.00");
    assertDecimal(resultsJson.get("finalEquity"), "9995.70");
    assertEquals(
        "2e0b44f92b2185d2779db177677b98f9ea80617b2d6544b69f5558d3e63dab92",
        resultsJson.get("canonicalHash").asString());
    assertEquals(1, resultsJson.get("tradeCount").asInt());
    JsonNode manifest =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("run-manifest.json")));
    assertEquals("COMPLETED", manifest.get("status").asString());
    assertEquals("MNQ-P4-SYNTHETIC-v1", manifest.get("calendarVersion").asString());
  }

  @Test
  void endOfDataVariantRetainsOpenPositionWithoutFabricatedClose() throws Exception {
    Path parent = Files.createDirectories(results.resolve("open"));
    try (var context =
        TradingApplication.application().run(p4Args(parent, "2026-03-09T14:01:00Z"))) {
      assertTrue(context.isActive());
    }
    Path runDir = parent.resolve("run-0001");
    JsonNode resultsJson =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("backtest-results.json")));
    assertEquals(0, resultsJson.get("closedTradeCount").asInt());
    assertEquals(0, resultsJson.get("tradeCount").asInt());
    assertTrue(resultsJson.get("winRate").isNull());
    assertEquals("NO_CLOSED_TRADES", resultsJson.get("winRateNullReason").asString());
    assertEquals("NO_CLOSED_TRADES", resultsJson.get("netExpectancyNullReason").asString());
    JsonNode open = resultsJson.get("openPosition");
    assertEquals("LONG", open.get("direction").asString());
    assertDecimal(open.get("entryPrice"), "21500.25");
    assertDecimal(open.get("markPrice"), "21499.25");
    assertDecimal(open.get("unrealizedGrossPnl"), "-2.00");
    assertEquals(1, resultsJson.get("fillCount").asInt());
    assertEquals(4, resultsJson.get("orderCount").asInt());
    var tradeLines = Files.readAllLines(runDir.resolve("trades.csv"));
    assertEquals(1, tradeLines.size());
    assertTrue(tradeLines.getFirst().startsWith("schema_version,trade_id,intent_id"));
    assertTrue(P6Csv.read(runDir.resolve("trades.csv")).isEmpty());
    Path fills = runDir.resolve("fills.csv");
    assertEquals(2, Files.readAllLines(fills).size());
    assertEquals("ENTRY", csvValue(fills, 0, "role"));
    assertEquals("21500.25", csvValue(fills, 0, "fill_price"));
    assertEquals("2026-03-09T14:01:00Z", csvValue(fills, 0, "watermark_utc"));
    String orders = Files.readString(runDir.resolve("orders.csv"));
    assertTrue(orders.contains("CANCELLED_END_OF_DATA"), orders);
    String events = Files.readString(runDir.resolve("events.jsonl"));
    assertTrue(events.contains("\"type\":\"EXIT_REQUESTED\""), events);
    assertTrue(events.contains("MANAGEMENT_EXIT"), events);
    assertTrue(events.contains("\"type\":\"ORDER_CANCELLED_END_OF_DATA\""), events);
    assertFalse(events.contains("FLAT_CONFIRMED"), events);
  }

  @Test
  void configuredQuantityFlowsFromBacktestingConfigurationIntoTtfmSignalAndFills()
      throws Exception {
    Path parent = Files.createDirectories(results.resolve("qty2"));
    String[] args = p4Args(parent, "2026-03-09T14:02:00Z");
    for (int i = 0; i < args.length; i++) {
      if (args[i].equals("--trading.backtesting.quantity=1")) {
        args[i] = "--trading.backtesting.quantity=2";
      }
    }
    try (var context = TradingApplication.application().run(args)) {
      assertTrue(context.isActive());
    }
    Path runDir = parent.resolve("run-0001");
    assertEquals(1, Files.readString(runDir.resolve("rejected-signals.csv")).lines().count());
    assertEquals("2", csvValue(runDir.resolve("trades.csv"), 0, "quantity"));
    assertEquals("2", csvValue(runDir.resolve("fills.csv"), 0, "quantity"));
    assertEquals("2", csvValue(runDir.resolve("fills.csv"), 1, "quantity"));
    JsonNode resultsJson =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("backtest-results.json")));
    assertEquals(1, resultsJson.get("closedTradeCount").asInt());
    assertEquals(2, resultsJson.get("fillCount").asInt());
    assertEquals(0, resultsJson.get("rejectedSignalCount").asInt());
  }

  @Test
  void warmupBoundaryEmitsNoWarmupOrdersOrLedgerAndPreservesCausalBias() throws Exception {
    Path parent = Files.createDirectories(results.resolve("warmup"));
    Instant boundary = Instant.parse("2026-03-09T14:00:00Z");
    String[] base = p4Args(parent, "2026-03-09T14:02:00Z");
    String[] args = java.util.Arrays.copyOf(base, base.length + 1);
    args[base.length] = "--trading.backtesting.evaluation-start=" + boundary;
    try (var context = TradingApplication.application().run(args)) {
      assertTrue(context.isActive());
    }
    Path runDir = parent.resolve("run-0001");
    var mapper = JsonMapper.builder().build();
    List<String> events = Files.readAllLines(runDir.resolve("events.jsonl"));
    assertFalse(events.isEmpty());
    boolean armedAtBoundary = false;
    for (String line : events) {
      JsonNode event = mapper.readTree(line);
      Instant watermark = Instant.parse(event.get("watermarkUtc").asString());
      assertFalse(watermark.isBefore(boundary), line);
      if (watermark.equals(boundary)
          && event.get("type").asString().equals("STRATEGY_DECISION")
          && event.get("detail").asString().contains("ENTRY_ARMED")) {
        armedAtBoundary = true;
      }
    }
    assertTrue(armedAtBoundary, events.toString());

    List<String> signals = Files.readAllLines(runDir.resolve("signals.csv"));
    assertEquals(2, signals.size());
    assertEquals(boundary.toString(), csvValue(runDir.resolve("signals.csv"), 0, "watermark_utc"));
    assertTrue(signals.get(1).contains("21500.00"), signals.get(1));
    assertTrue(signals.get(1).contains("21498.00"), signals.get(1));
    assertTrue(signals.get(1).contains("21504.00"), signals.get(1));

    Path equity = runDir.resolve("equity-curve.csv");
    int equityRows = Files.readAllLines(equity).size() - 1;
    assertTrue(equityRows >= 1);
    assertEquals(boundary.toString(), csvValue(equity, 0, "watermark_utc"));
    for (int row = 0; row < equityRows; row++) {
      assertFalse(Instant.parse(csvValue(equity, row, "watermark_utc")).isBefore(boundary));
    }
    Path orders = runDir.resolve("orders.csv");
    for (int row = 0; row < Files.readAllLines(orders).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(orders, row, "submitted_at_utc")).isBefore(boundary));
    }
    Path fills = runDir.resolve("fills.csv");
    for (int row = 0; row < Files.readAllLines(fills).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(fills, row, "watermark_utc")).isBefore(boundary));
    }
    Path trades = runDir.resolve("trades.csv");
    for (int row = 0; row < Files.readAllLines(trades).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(trades, row, "entry_watermark_utc")).isBefore(boundary));
    }

    JsonNode resultsJson =
        mapper.readTree(Files.readString(runDir.resolve("backtest-results.json")));
    assertEquals(1, resultsJson.get("signalCount").asInt());
    assertEquals(1, resultsJson.get("closedTradeCount").asInt());
    assertDecimal(resultsJson.get("netPnl"), "-4.30");
  }

  @Test
  void independentRunsProduceEqualCanonicalHashAcrossDifferentResultsParents() throws Exception {
    Path parentA = Files.createDirectories(results.resolve("a"));
    Path parentB = Files.createDirectories(results.resolve("b"));
    try (var context =
        TradingApplication.application().run(p4Args(parentA, "2026-03-09T14:02:00Z"))) {
      assertTrue(context.isActive());
    }
    try (var context =
        TradingApplication.application().run(p4Args(parentB, "2026-03-09T14:02:00Z"))) {
      assertTrue(context.isActive());
    }
    String hashA = canonicalHash(parentA.resolve("run-0001"));
    String hashB = canonicalHash(parentB.resolve("run-0001"));
    assertEquals(hashA, hashB);
    assertEquals(
        Files.readString(parentA.resolve("run-0001/backtest-results.json")),
        Files.readString(parentB.resolve("run-0001/backtest-results.json")));
  }

  @Test
  void cliProcessReportsActualOrdersRunDirectoryAndNoLegacyManifest() throws Exception {
    Path parentA = Files.createDirectories(results.resolve("cli-a"));
    Path parentB = Files.createDirectories(results.resolve("cli-b"));
    Path logs = Files.createDirectories(results.resolve("logs"));
    var cliA = CliProcess.run(logs, p4Args(parentA, "2026-03-09T14:02:00Z"));
    assertEquals(0, cliA.exitCode(), cliA.output());
    assertTrue(cliA.output().contains("ReplayCompleted orders=4"), cliA.output());
    assertTrue(cliA.output().contains("RunDirectory="), cliA.output());
    assertTrue(Files.isDirectory(parentA.resolve("run-0001")));
    assertFalse(Files.exists(parentA.resolve("manifest.json")));
    var cliB = CliProcess.run(logs, p4Args(parentB, "2026-03-09T14:02:00Z"));
    assertEquals(0, cliB.exitCode(), cliB.output());
    assertEquals(
        canonicalHash(parentA.resolve("run-0001")), canonicalHash(parentB.resolve("run-0001")));
    assertEquals(
        Files.readString(parentA.resolve("run-0001/backtest-results.json")),
        Files.readString(parentB.resolve("run-0001/backtest-results.json")));
  }

  static String[] p4Args(Path resultsDirectory, String end) {
    return new String[] {
      "--trading.market-data.start=2026-02-01T23:00:00Z",
      "--trading.market-data.end=" + end,
      "--trading.market-data.csv-path=" + FIXTURE.resolve("bars.csv"),
      "--trading.market-data.instrument-metadata-path=" + FIXTURE.resolve("instruments.yaml"),
      "--trading.market-data.calendar-path=" + FIXTURE.resolve("calendar.yaml"),
      "--trading.market-data.contract-id=MNQ-SYNTHETIC",
      "--trading.market-data.timeframes=1m,15m,1h,4h,1d",
      "--trading.market-data.calendar-revision=MNQ-P4-SYNTHETIC-v1",
      "--trading.market-data.results-directory=" + resultsDirectory,
      "--trading.strategies.enabled-profile-ids=" + PROFILE,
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

  private static String csvValue(Path file, int rowIndex, String column) throws IOException {
    List<String> lines = Files.readAllLines(file);
    String[] header = lines.getFirst().split(",");
    int columnIndex = -1;
    for (int i = 0; i < header.length; i++) {
      if (header[i].equals(column)) {
        columnIndex = i;
      }
    }
    assertTrue(columnIndex >= 0, column);
    return lines.get(rowIndex + 1).split(",")[columnIndex];
  }

  private static String canonicalHash(Path runDir) throws IOException {
    return JsonMapper.builder()
        .build()
        .readTree(Files.readString(runDir.resolve("backtest-results.json")))
        .get("canonicalHash")
        .asString();
  }

  private static void assertDecimal(JsonNode node, String expected) {
    assertEquals(
        0, new java.math.BigDecimal(node.asString()).compareTo(new java.math.BigDecimal(expected)));
  }
}
