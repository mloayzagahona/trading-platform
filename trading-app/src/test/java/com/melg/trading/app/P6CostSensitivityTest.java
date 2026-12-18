package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Independent accounting oracle for the frozen P4 case under zero, baseline, and stressed costs.
 */
class P6CostSensitivityTest {
  private static final BigDecimal POINT_VALUE = new BigDecimal("2.00");
  private static final BigDecimal TICK_VALUE = new BigDecimal("0.50");
  private static final BigDecimal INITIAL_CAPITAL = new BigDecimal("10000.00");
  @TempDir Path temporary;

  @Test
  void zeroBaselineAndDoubledCostsReconcileWithoutDoubleCountingSlippage() throws Exception {
    Path zero = Files.createDirectories(temporary.resolve("zero"));
    Path baseline = Files.createDirectories(temporary.resolve("baseline"));
    Path stressed = Files.createDirectories(temporary.resolve("stressed"));

    run(zero, "0.00", 0, 0);
    run(baseline, "0.40", 1, 1);
    run(stressed, "0.80", 2, 2);

    // Zero cost: target rearms after the 21500.00 entry and the open position is marked at
    // 21499.00.
    JsonNode zeroResult = result(zero);
    assertEquals(0, zeroResult.get("closedTradeCount").asInt());
    assertEquals(0, zeroResult.get("netPnl").decimalValue().compareTo(BigDecimal.ZERO));
    assertEquals(
        0, zeroResult.get("finalEquity").decimalValue().compareTo(new BigDecimal("9998.00")));
    assertEquals(0, zeroResult.get("finalCash").decimalValue().compareTo(INITIAL_CAPITAL));
    JsonNode zeroOpen = zeroResult.get("openPosition");
    assertNotNull(zeroOpen);
    assertEquals(
        0, zeroOpen.get("entryPrice").decimalValue().compareTo(new BigDecimal("21500.00")));
    assertEquals(0, zeroOpen.get("markPrice").decimalValue().compareTo(new BigDecimal("21499.00")));
    assertEquals(
        0, zeroOpen.get("unrealizedGrossPnl").decimalValue().compareTo(new BigDecimal("-2.00")));
    assertEquals(0, zeroOpen.get("plannedRisk").decimalValue().compareTo(new BigDecimal("4.00")));
    assertEquals(
        0, zeroOpen.get("targetPrice").decimalValue().compareTo(new BigDecimal("21504.00")));
    var zeroFills = P6Csv.read(zero.resolve("run-0001/fills.csv"));
    assertEquals(1, zeroFills.size());
    assertEquals("ENTRY", zeroFills.getFirst().get("role"));
    assertEquals("21500.00", zeroFills.getFirst().get("fill_price"));
    for (String costColumn : java.util.List.of("fee", "spread_cost", "slippage_amount")) {
      assertEquals(
          0, BigDecimal.ZERO.compareTo(new BigDecimal(zeroFills.getFirst().get(costColumn))));
    }
    var zeroEvents =
        Files.readAllLines(zero.resolve("run-0001/events.jsonl")).stream()
            .map(line -> JsonMapper.builder().build().readTree(line))
            .toList();
    assertTrue(
        zeroEvents.stream()
            .anyMatch(event ->
                "TARGET_MODIFIED".equals(event.get("type").asString())
                    && "21504.00".equals(event.get("detail").asString())));
    var zeroTradeLines = Files.readAllLines(zero.resolve("run-0001/trades.csv"));
    assertEquals(1, zeroTradeLines.size());
    assertTrue(zeroTradeLines.getFirst().startsWith("schema_version,trade_id,intent_id"));
    assertTrue(P6Csv.read(zero.resolve("run-0001/trades.csv")).isEmpty());

    assertClosedCase(
        baseline,
        new BigDecimal("0.40"),
        1,
        new BigDecimal("21500.25"),
        new BigDecimal("21498.75"),
        new BigDecimal("-4.30"),
        new BigDecimal("6.30"),
        new BigDecimal("9995.70"));
    assertClosedCase(
        stressed,
        new BigDecimal("0.80"),
        2,
        new BigDecimal("21500.50"),
        new BigDecimal("21498.50"),
        new BigDecimal("-6.60"),
        new BigDecimal("8.60"),
        new BigDecimal("9993.40"));

    // Only the three cost inputs and output directory differ across the fixed cases.
    String[] zeroArgs = args(zero.resolve("unused"), "0.00", 0, 0);
    String[] baselineArgs = args(baseline.resolve("unused"), "0.40", 1, 1);
    String[] stressedArgs = args(stressed.resolve("unused"), "0.80", 2, 2);
    assertEquals(nonCostSignature(zeroArgs), nonCostSignature(baselineArgs));
    assertEquals(nonCostSignature(baselineArgs), nonCostSignature(stressedArgs));
    assertEquals(
        semanticConfigurationWithoutCosts(zero), semanticConfigurationWithoutCosts(baseline));
    assertEquals(
        semanticConfigurationWithoutCosts(baseline), semanticConfigurationWithoutCosts(stressed));
  }

  private static String semanticConfigurationWithoutCosts(Path parent) throws Exception {
    String configuration = manifest(parent).get("semanticConfiguration").asString();
    return configuration
        .lines()
        .filter(line -> !line.startsWith("backtesting.feePerContractPerSide="))
        .filter(line -> !line.startsWith("backtesting.spreadTicks="))
        .filter(line -> !line.startsWith("backtesting.slippageTicksPerMarketOrStopFill="))
        .sorted()
        .collect(java.util.stream.Collectors.joining("\n"));
  }

  private static JsonNode manifest(Path parent) throws Exception {
    return JsonMapper.builder()
        .build()
        .readTree(Files.readString(parent.resolve("run-0001/run-manifest.json")));
  }

  private void assertClosedCase(
      Path parent,
      BigDecimal feePerSide,
      int ticks,
      BigDecimal expectedEntry,
      BigDecimal expectedExit,
      BigDecimal expectedNet,
      BigDecimal expectedPlannedRisk,
      BigDecimal expectedEquity)
      throws Exception {
    Path run = parent.resolve("run-0001");
    JsonNode result = result(parent);
    assertEquals(1, result.get("closedTradeCount").asInt());
    assertEquals(0, result.get("netPnl").decimalValue().compareTo(expectedNet));
    assertEquals(0, result.get("finalEquity").decimalValue().compareTo(expectedEquity));
    assertTrue(result.get("openPosition").isNull());

    var fills = P6Csv.read(run.resolve("fills.csv"));
    assertEquals(2, fills.size());
    assertEquals(0, new BigDecimal(fills.get(0).get("fill_price")).compareTo(expectedEntry));
    assertEquals(0, new BigDecimal(fills.get(1).get("fill_price")).compareTo(expectedExit));
    BigDecimal fees =
        fills.stream()
            .map(row -> new BigDecimal(row.get("fee")))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal spread =
        fills.stream()
            .map(row -> new BigDecimal(row.get("spread_cost")))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal slippage =
        fills.stream()
            .map(row -> new BigDecimal(row.get("slippage_amount")))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal expectedFees =
        feePerSide.multiply(BigDecimal.valueOf(2)).setScale(2, RoundingMode.HALF_UP);
    BigDecimal expectedSpread = TICK_VALUE.multiply(BigDecimal.valueOf(ticks));
    BigDecimal expectedSlippage = TICK_VALUE.multiply(BigDecimal.valueOf(ticks * 2L));
    assertEquals(0, fees.compareTo(expectedFees));
    assertEquals(0, spread.compareTo(expectedSpread));
    assertEquals(0, slippage.compareTo(expectedSlippage));
    assertEquals(0, result.get("fees").decimalValue().compareTo(expectedFees));
    assertEquals(0, result.get("spreadCost").decimalValue().compareTo(expectedSpread));
    assertEquals(0, result.get("slippageCost").decimalValue().compareTo(expectedSlippage));

    // Slippage is already in executable fill prices; subtract fees and spread only once from net.
    BigDecimal gross = expectedExit.subtract(expectedEntry).multiply(POINT_VALUE);
    BigDecimal net = gross.subtract(expectedFees).subtract(expectedSpread);
    assertEquals(0, gross.compareTo(result.get("grossPnl").decimalValue()));
    assertEquals(0, net.compareTo(expectedNet));
    BigDecimal plannedRisk =
        new BigDecimal("2.00")
            .multiply(POINT_VALUE)
            .add(expectedFees)
            .add(expectedSpread)
            .add(expectedSlippage);
    var trade = P6Csv.read(run.resolve("trades.csv")).getFirst();
    assertEquals(0, new BigDecimal(trade.get("planned_risk")).compareTo(plannedRisk));
    assertEquals(0, new BigDecimal(trade.get("net_pnl")).compareTo(net));
    assertEquals("MANAGEMENT_EXIT", trade.get("exit_reason"));
  }

  private static void run(Path parent, String fee, int spreadTicks, int slippageTicks)
      throws Exception {
    String[] args = args(parent, fee, spreadTicks, slippageTicks);
    try (var context = TradingApplication.application().run(args)) {
      assertTrue(context.isActive());
    }
  }

  private static String[] args(Path parent, String fee, int spreadTicks, int slippageTicks) {
    String[] base = P4FixtureReplayTest.p4Args(parent, "2026-03-09T14:02:00Z");
    return Arrays.stream(base)
        .map(arg -> {
          if (arg.startsWith("--trading.backtesting.fee-per-contract-per-side=")) {
            return "--trading.backtesting.fee-per-contract-per-side=" + fee;
          }
          if (arg.startsWith("--trading.backtesting.spread-ticks=")) {
            return "--trading.backtesting.spread-ticks=" + spreadTicks;
          }
          if (arg.startsWith("--trading.backtesting.slippage-ticks-per-market-or-stop-fill=")) {
            return "--trading.backtesting.slippage-ticks-per-market-or-stop-fill=" + slippageTicks;
          }
          return arg;
        })
        .toArray(String[]::new);
  }

  private static List<String> nonCostSignature(String[] args) {
    return Arrays.stream(args)
        .filter(arg -> !arg.startsWith("--trading.backtesting.fee-per-contract-per-side="))
        .filter(arg -> !arg.startsWith("--trading.backtesting.spread-ticks="))
        .filter(
            arg -> !arg.startsWith("--trading.backtesting.slippage-ticks-per-market-or-stop-fill="))
        .filter(arg -> !arg.startsWith("--trading.market-data.results-directory="))
        .toList();
  }

  private static JsonNode result(Path parent) throws Exception {
    return JsonMapper.builder()
        .build()
        .readTree(Files.readString(parent.resolve("run-0001/backtest-results.json")));
  }
}
