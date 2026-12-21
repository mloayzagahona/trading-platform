package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.CONTRACT;
import static com.melg.trading.backtesting.BacktestingFixtures.PROFILE;
import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.bar;
import static com.melg.trading.backtesting.BacktestingFixtures.intent;
import static com.melg.trading.backtesting.BacktestingFixtures.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.strategy.ArbitrationDecision;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BacktestingEngineTest {
  private static final Instant W1 = T0.plusSeconds(60);
  private static final Instant W2 = T0.plusSeconds(120);
  private static final Instant W3 = T0.plusSeconds(180);

  @Test
  void sameWatermarkFillFeedbackLoopMetricsReportsAndCanonicalRepeatability(@TempDir Path root)
      throws Exception {
    Path parent1 = Files.createDirectories(root.resolve("one"));
    Path parent2 = Files.createDirectories(root.resolve("two"));
    List<CandleBar> bars =
        List.of(
            bar(W1, "21499.00", "21501.00", "21498.75", "21499.50"),
            bar(W2, "21499.00", "21500.50", "21499.00", "21499.25"),
            bar(W3, "21499.00"));
    ScriptedPort port =
        new ScriptedPort((analysis, context) -> {
          Instant watermark = analysis.snapshot().watermark();
          if (watermark.equals(W1)) {
            TradeIntent intent =
                intent(
                    "i1",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          if (watermark.equals(W2)) {
            assertTrue(
                context.reports().stream()
                    .anyMatch(r ->
                        r.type() == ExecutionReportType.FULL_FILL
                            && r.intentId().equals("i1")
                            && r.price().compareTo(new java.math.BigDecimal("21500.25")) == 0));
            assertTrue(context.exposedContracts().contains(CONTRACT));
            var request =
                new ProtectiveRequest(
                    "exit:i1",
                    PROFILE,
                    CONTRACT,
                    ProtectiveAction.EXIT_POSITION,
                    "i1",
                    W2,
                    "actual-fill room failed");
            return new StrategyEvaluationBatch(
                W2,
                List.of(
                    new ProfileEvaluation(
                        PROFILE,
                        new StrategyOutcome(List.of(), List.of(), List.of(request), List.of()))),
                new ArbitrationResult(List.of()),
                List.of(request));
          }
          if (watermark.equals(W3)) {
            assertTrue(
                context.reports().stream()
                    .anyMatch(r ->
                        r.type() == ExecutionReportType.FLAT_CONFIRMED
                            && r.reason().equals("MANAGEMENT_EXIT")));
            assertTrue(context.exposedContracts().isEmpty());
          }
          return emptyBatch(watermark);
        });
    BacktestResult first =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent1), source(bars), new PassthroughBarAggregation(), port);
    assertEquals("run-0001", first.runDirectory().getFileName().toString());
    assertTrue(first.canonicalHash().matches("[0-9a-f]{64}"));
    assertEquals(1, first.signalCount());
    assertEquals(0, first.rejectedSignalCount());
    assertEquals(4, first.orderCount());
    assertEquals(1, first.trades().size());
    assertEquals(3, first.equityCurve().size());
    assertTrue(first.openPosition() == null);
    var trade = first.trades().getFirst();
    assertEquals(new java.math.BigDecimal("21500.25"), trade.entryPrice());
    assertEquals(new java.math.BigDecimal("21498.75"), trade.exitPrice());
    assertEquals(new java.math.BigDecimal("-3.00"), trade.grossPnl());
    assertEquals(new java.math.BigDecimal("-4.30"), trade.netPnl());
    assertEquals(new java.math.BigDecimal("6.30"), trade.plannedRisk());
    assertEquals(new java.math.BigDecimal("0.80"), trade.fees());
    assertEquals(new java.math.BigDecimal("0.50"), trade.spreadCost());
    assertEquals(new java.math.BigDecimal("1.00"), trade.slippageCost());
    assertEquals("MANAGEMENT_EXIT", trade.exitReason());
    var metrics = first.metrics();
    assertEquals(1, metrics.closedTradeCount());
    assertEquals(new java.math.BigDecimal("0.000000"), metrics.winRate());
    assertEquals(new java.math.BigDecimal("0.00"), metrics.profitFactor());
    assertEquals(new java.math.BigDecimal("-0.682540"), metrics.netExpectancyR());
    assertEquals(new java.math.BigDecimal("4.30"), metrics.maxDrawdown());
    assertEquals(new java.math.BigDecimal("0.0430"), metrics.maxDrawdownPercent());
    assertEquals(new java.math.BigDecimal("9997.35"), first.equityCurve().get(1).equity());
    assertEquals(new java.math.BigDecimal("9995.70"), metrics.finalEquity());
    assertEquals(new java.math.BigDecimal("9995.70"), metrics.finalCash());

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
      assertTrue(Files.exists(first.runDirectory().resolve(file)), file);
    }
    assertFalse(Files.exists(parent1.resolve("manifest.json")));
    String manifest = Files.readString(first.runDirectory().resolve("run-manifest.json"));
    assertTrue(manifest.contains("\"status\":\"COMPLETED\""));
    assertTrue(manifest.contains("\"enabledProfileIds\":[\"" + PROFILE + "\"]"));
    String results = Files.readString(first.runDirectory().resolve("backtest-results.json"));
    assertTrue(results.contains("\"canonicalHash\":\"" + first.canonicalHash() + "\""));
    String signals = Files.readString(first.runDirectory().resolve("signals.csv"));
    assertTrue(signals.contains("SELECTED"));
    assertTrue(signals.contains("risk:decision:1"));
    String orders = Files.readString(first.runDirectory().resolve("orders.csv"));
    assertTrue(orders.contains("PROTECTIVE_STOP"));
    assertTrue(orders.contains("PROTECTIVE_TARGET"));
    String events = Files.readString(first.runDirectory().resolve("events.jsonl"));
    assertTrue(events.contains("\"type\":\"ENTRY_FILLED\""));
    assertTrue(
        events.contains("\"type\":\"STRATEGY_DECISION\"") || !events.contains("STRATEGY_DECISION"));
    assertTrue(events.lines().count() > 5);

    ScriptedPort secondPort = new ScriptedPort(port.handler);
    BacktestResult second =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent2), source(bars), new PassthroughBarAggregation(), secondPort);
    assertEquals("run-0001", second.runDirectory().getFileName().toString());
    assertEquals(first.canonicalHash(), second.canonicalHash());
    assertEquals(
        Files.readString(first.runDirectory().resolve("backtest-results.json")),
        Files.readString(second.runDirectory().resolve("backtest-results.json")));
    assertNotEquals(first.runDirectory().toAbsolutePath(), second.runDirectory().toAbsolutePath());
  }

  @Test
  void postEvaluationRiskAndArbitrationRejectionsDeliverNextWatermarkFeedback(@TempDir Path root)
      throws Exception {
    Path parent = Files.createDirectories(root.resolve("risk"));
    List<CandleBar> bars = List.of(bar(W1, "21499.00"), bar(W2, "21499.00"));
    ScriptedPort riskPort =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W1)) {
            TradeIntent offTick =
                intent(
                    "bad",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.10",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, offTick)));
          }
          if (analysis.snapshot().watermark().equals(W2)) {
            assertTrue(
                context.reports().stream()
                    .anyMatch(r ->
                        r.type() == ExecutionReportType.REJECTED
                            && r.intentId().equals("bad")
                            && r.reason().equals("OFF_TICK_PRICE")));
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    BacktestResult riskResult =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent), source(bars), new PassthroughBarAggregation(), riskPort);
    assertEquals(1, riskResult.signalCount());
    assertEquals(1, riskResult.rejectedSignalCount());
    assertEquals(0, riskResult.orderCount());
    assertTrue(
        Files.readString(riskResult.runDirectory().resolve("rejected-signals.csv"))
            .contains("OFF_TICK_PRICE"));
    assertTrue(
        Files.readString(riskResult.runDirectory().resolve("signals.csv")).contains("REJECTED"));

    Path arbParent = Files.createDirectories(root.resolve("arb"));
    ScriptedPort arbPort =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W1)) {
            TradeIntent winner =
                intent(
                    "win",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            TradeIntent loser =
                new TradeIntent(
                    "lose",
                    "other-profile",
                    CONTRACT,
                    Direction.LONG,
                    "RESTING_STOP",
                    new java.math.BigDecimal("21500.00"),
                    new java.math.BigDecimal("21498.00"),
                    new java.math.BigDecimal("21504.00"),
                    1,
                    W1,
                    W1.plusSeconds(3600),
                    "setup:lose",
                    List.of());
            return new StrategyEvaluationBatch(
                W1,
                List.of(
                    new ProfileEvaluation(
                        PROFILE,
                        new StrategyOutcome(List.of(), List.of(winner), List.of(), List.of())),
                    new ProfileEvaluation(
                        "other-profile",
                        new StrategyOutcome(List.of(), List.of(loser), List.of(), List.of()))),
                new ArbitrationResult(
                    List.of(
                        new ArbitrationDecision(
                            "win", PROFILE, ArbitrationStatus.SELECTED, "winner"),
                        new ArbitrationDecision(
                            "lose",
                            "other-profile",
                            ArbitrationStatus.REJECTED_PRIORITY,
                            "lower priority"))),
                List.of());
          }
          if (analysis.snapshot().watermark().equals(W2)) {
            assertTrue(
                context.reports().stream()
                    .anyMatch(r ->
                        r.type() == ExecutionReportType.REJECTED
                            && r.intentId().equals("lose")
                            && r.reason().equals("lower priority")));
            assertTrue(context.exposedContracts().contains(CONTRACT));
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    BacktestResult arbResult =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(arbParent), source(bars), new PassthroughBarAggregation(), arbPort);
    assertEquals(2, arbResult.signalCount());
    assertEquals(1, arbResult.rejectedSignalCount());
    assertEquals(1, arbResult.orderCount());
    String rejected = Files.readString(arbResult.runDirectory().resolve("rejected-signals.csv"));
    assertTrue(rejected.contains("ARBITRATION"));
    assertTrue(rejected.contains("lower priority"));
  }

  @Test
  void failurePropagationPublishesOnlyFailedManifestAndIncludesDiagnostic(@TempDir Path root)
      throws Exception {
    Path parent = Files.createDirectories(root.resolve("failure"));
    List<CandleBar> bars = List.of(bar(W1, "21499.00"), bar(W2, "21499.00"));
    ScriptedPort failing =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W2)) {
            throw new IllegalStateException("fixture boom");
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    var failure =
        assertThrows(
            BacktestingException.class,
            () ->
                new BacktestingEngine(new ReplayCoordinator())
                    .execute(
                        request(parent), source(bars), new PassthroughBarAggregation(), failing));
    assertTrue(failure.getMessage().contains("watermark=" + W2), failure::getMessage);
    assertTrue(failure.getMessage().contains("fixture boom"), failure::getMessage);
    Path runDir = parent.resolve("run-0001");
    assertTrue(Files.isDirectory(runDir));
    assertEquals(
        List.of("run-manifest.json"),
        Files.list(runDir).map(p -> p.getFileName().toString()).toList());
    String manifest = Files.readString(runDir.resolve("run-manifest.json"));
    assertTrue(manifest.contains("\"status\":\"FAILED\""));
    assertTrue(manifest.contains("fixture boom"));

    Path malformedParent = Files.createDirectories(root.resolve("malformed"));
    ScriptedPort malformed =
        new ScriptedPort((analysis, context) -> {
          TradeIntent invalid =
              new TradeIntent(
                  "bad",
                  PROFILE,
                  CONTRACT,
                  Direction.LONG,
                  "MARKET",
                  new java.math.BigDecimal("20000.00"),
                  new java.math.BigDecimal("20010.00"),
                  new java.math.BigDecimal("20020.00"),
                  1,
                  W1,
                  W1.plusSeconds(3600),
                  "setup:bad",
                  List.of());
          return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, invalid)));
        });
    var malformedFailure =
        assertThrows(
            BacktestingException.class,
            () ->
                new BacktestingEngine(new ReplayCoordinator())
                    .execute(
                        request(malformedParent),
                        source(List.of(bar(W1, "20000.00"))),
                        new PassthroughBarAggregation(),
                        malformed));
    assertTrue(
        malformedFailure.getMessage().contains("long intent requires stop < entry < target"));
    assertTrue(Files.exists(malformedParent.resolve("run-0001/run-manifest.json")));
  }

  @Test
  void pendingEntryBlocksAdditionalExposureAcrossLaterWatermarks(@TempDir Path root)
      throws Exception {
    Path parent = Files.createDirectories(root.resolve("pending-exposure"));
    List<CandleBar> bars = List.of(bar(W1, "21499.00"), bar(W2, "21499.00"));
    ScriptedPort port =
        new ScriptedPort((analysis, context) -> {
          Instant watermark = analysis.snapshot().watermark();
          if (watermark.equals(W1)) {
            TradeIntent first =
                intent(
                    "pending-first",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, first)));
          }
          if (watermark.equals(W2)) {
            assertTrue(context.exposedContracts().contains(CONTRACT));
            TradeIntent second =
                intent(
                    "pending-second",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W2,
                    W2.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, second)));
          }
          return emptyBatch(watermark);
        });
    BacktestResult result =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent), source(bars), new PassthroughBarAggregation(), port);
    assertEquals(2, result.signalCount());
    assertEquals(1, result.rejectedSignalCount());
    assertEquals(1, result.orderCount());
    String rejected = Files.readString(result.runDirectory().resolve("rejected-signals.csv"));
    assertTrue(rejected.contains("pending-second"), rejected);
    assertTrue(rejected.contains("EXPOSURE_LIMIT"), rejected);
    String orders = Files.readString(result.runDirectory().resolve("orders.csv"));
    assertTrue(orders.contains("pending-first"), orders);
    assertFalse(orders.contains("pending-second"), orders);
  }

  @Test
  void noFillInSignalIntervalAndPrefixInvarianceAndEmptyRunArtifacts(@TempDir Path root)
      throws Exception {
    Path signalParent = Files.createDirectories(root.resolve("signal"));
    List<CandleBar> spike = List.of(bar(W1, "21499.00", "22000.00", "21498.00", "21999.00"));
    ScriptedPort signalPort =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W1)) {
            TradeIntent intent =
                intent(
                    "signal",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    BacktestResult signalResult =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(signalParent), source(spike), new PassthroughBarAggregation(), signalPort);
    assertTrue(signalResult.fills().isEmpty());
    assertEquals(1, signalResult.orderCount());
    assertEquals(
        com.melg.trading.core.backtesting.OrderStatus.CANCELLED_END_OF_DATA,
        signalResult.orders().getFirst().status());

    Path prefixParent = Files.createDirectories(root.resolve("prefix"));
    ScriptedPort prefixPort =
        new ScriptedPort((analysis, context) -> emptyBatch(analysis.snapshot().watermark()));
    List<CandleBar> prefixBars =
        List.of(bar(W1, "20000.00"), bar(W2, "20001.00"), bar(W3, "20002.00"));
    List<CandleBar> changedBars =
        List.of(bar(W1, "20000.00"), bar(W2, "20001.00"), bar(W3, "20099.00"));
    BacktestResult base =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(prefixParent),
                source(prefixBars),
                new PassthroughBarAggregation(),
                prefixPort);
    Path changedParent = Files.createDirectories(root.resolve("changed"));
    BacktestResult changed =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(changedParent),
                source(changedBars),
                new PassthroughBarAggregation(),
                prefixPort);
    assertEquals(
        base.equityCurve().stream().filter(p -> !p.watermark().isAfter(W2)).toList(),
        changed.equityCurve().stream().filter(p -> !p.watermark().isAfter(W2)).toList());
    assertEquals(
        base.events().stream().filter(e -> !e.watermark().isAfter(W2)).toList(),
        changed.events().stream().filter(e -> !e.watermark().isAfter(W2)).toList());
    assertEquals(0, base.signalCount());
    assertEquals(0, base.orderCount());
    assertEquals(0, base.trades().size());
    assertTrue(base.openPosition() == null);
    assertTrue(base.metrics().winRate() == null);
    assertTrue(base.metrics().netExpectancyR() == null);
    assertEquals(9, Files.list(base.runDirectory()).count());
    assertTrue(Files.readString(base.runDirectory().resolve("signals.csv")).lines().count() == 1);
    assertTrue(Files.readString(base.runDirectory().resolve("orders.csv")).lines().count() == 1);
  }

  @Test
  void t24SessionFlattenExecutesEligibleExitAndCancelPreventsFill(@TempDir Path root)
      throws Exception {
    Path flattenParent = Files.createDirectories(root.resolve("flatten"));
    List<CandleBar> flattenBars =
        List.of(
            bar(W1, "21499.00", "21499.50", "21498.75", "21499.00"),
            bar(W2, "21499.00", "21500.50", "21498.75", "21499.50"),
            bar(W3, "21500.00", "21500.50", "21499.00", "21500.00"));
    ScriptedPort flattenPort =
        new ScriptedPort((analysis, context) -> {
          Instant watermark = analysis.snapshot().watermark();
          if (watermark.equals(W1)) {
            TradeIntent intent =
                intent(
                    "flatten-open",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          if (watermark.equals(W2)) {
            var request =
                new ProtectiveRequest(
                    "exit:flatten-open",
                    PROFILE,
                    CONTRACT,
                    ProtectiveAction.EXIT_POSITION,
                    "flatten-open",
                    W2,
                    "flatten deadline");
            return new StrategyEvaluationBatch(
                W2,
                List.of(
                    new ProfileEvaluation(
                        PROFILE,
                        new StrategyOutcome(List.of(), List.of(), List.of(request), List.of()))),
                new ArbitrationResult(List.of()),
                List.of(request));
          }
          return emptyBatch(watermark);
        });
    BacktestResult flattened =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(flattenParent),
                source(flattenBars),
                new PassthroughBarAggregation(),
                flattenPort);
    assertEquals(1, flattened.trades().size());
    var trade = flattened.trades().getFirst();
    assertEquals("STRATEGY_FLATTEN", trade.exitReason());
    assertEquals(new java.math.BigDecimal("21499.75"), trade.exitPrice());
    assertEquals(2, flattened.fills().size());
    assertTrue(flattened.openPosition() == null);
    assertEquals(1, flattened.metrics().closedTradeCount());

    Path cancelParent = Files.createDirectories(root.resolve("cancel"));
    List<CandleBar> cancelBars =
        List.of(
            bar(W1, "21499.00", "21499.50", "21498.75", "21499.00"),
            bar(W2, "21499.00", "21499.50", "21498.00", "21499.00"),
            bar(W3, "21499.00", "21501.00", "21499.00", "21500.50"));
    ScriptedPort cancelPort =
        new ScriptedPort((analysis, context) -> {
          Instant watermark = analysis.snapshot().watermark();
          if (watermark.equals(W1)) {
            TradeIntent intent =
                intent(
                    "flatten-cancel",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          if (watermark.equals(W2)) {
            var request =
                new ProtectiveRequest(
                    "cancel:flatten-cancel",
                    PROFILE,
                    CONTRACT,
                    ProtectiveAction.CANCEL_ENTRY,
                    "flatten-cancel",
                    W2,
                    "flatten deadline");
            return new StrategyEvaluationBatch(
                W2,
                List.of(
                    new ProfileEvaluation(
                        PROFILE,
                        new StrategyOutcome(List.of(), List.of(), List.of(request), List.of()))),
                new ArbitrationResult(List.of()),
                List.of(request));
          }
          return emptyBatch(watermark);
        });
    BacktestResult cancelled =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(cancelParent),
                source(cancelBars),
                new PassthroughBarAggregation(),
                cancelPort);
    assertTrue(cancelled.fills().isEmpty());
    assertEquals(1, cancelled.orderCount());
    assertTrue(cancelled.openPosition() == null);
    assertTrue(cancelled.trades().isEmpty());
    assertEquals(
        com.melg.trading.core.backtesting.OrderStatus.CANCELLED,
        cancelled.orders().getFirst().status());
  }

  @Test
  void endOfDataOpenPositionStaysSeparateAndMarked(@TempDir Path root) throws Exception {
    Path parent = Files.createDirectories(root.resolve("open"));
    List<CandleBar> bars =
        List.of(
            bar(W1, "21499.00", "21500.00", "21499.00", "21500.00"),
            bar(W2, "21500.00", "21500.50", "21499.00", "21500.00"));
    ScriptedPort port =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W1)) {
            TradeIntent intent =
                intent(
                    "open-position",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21510.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    BacktestResult result =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent), source(bars), new PassthroughBarAggregation(), port);
    OpenPosition open = result.openPosition();
    assertTrue(open != null);
    assertEquals(new java.math.BigDecimal("21500.25"), open.entryPrice());
    assertEquals(W2, open.markWatermark());
    assertEquals(new java.math.BigDecimal("21500.00"), open.markPrice());
    assertEquals(new java.math.BigDecimal("-0.50"), open.unrealizedGrossPnl());
    assertEquals(new java.math.BigDecimal("0.65"), open.entryCostsPaid());
    assertEquals(new java.math.BigDecimal("9999.35"), result.metrics().finalCash());
    assertEquals(new java.math.BigDecimal("9998.85"), result.metrics().finalEquity());
    assertEquals(1, result.fills().size());
    assertTrue(result.trades().isEmpty());
    assertEquals(0, result.metrics().closedTradeCount());
    assertTrue(result.metrics().openPosition() != null);
    assertTrue(result.events().stream().noneMatch(e -> e.type().equals("FLAT_CONFIRMED")));
    String trades = Files.readString(result.runDirectory().resolve("trades.csv"));
    assertEquals(1, trades.lines().count());
    String results = Files.readString(result.runDirectory().resolve("backtest-results.json"));
    assertTrue(results.contains("\"openPosition\":{"));
    assertTrue(results.contains("\"unrealizedGrossPnl\":"));
  }

  @Test
  void strategyTargetModificationIsForwardedIntoExecutionBeforeNextInterval(@TempDir Path root)
      throws Exception {
    Path parent = Files.createDirectories(root.resolve("rearm"));
    List<CandleBar> bars =
        List.of(
            bar(W1, "21499.00"),
            bar(W2, "21499.00", "21500.50", "21498.75", "21499.50"),
            bar(W3, "21499.00", "21504.50", "21499.00", "21504.00"),
            bar(W3.plusSeconds(60), "21504.00", "21505.00", "21503.00", "21504.50"));
    ScriptedPort port =
        new ScriptedPort((analysis, context) -> {
          Instant watermark = analysis.snapshot().watermark();
          if (watermark.equals(W1)) {
            TradeIntent intent =
                intent(
                    "rearm",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          if (watermark.equals(W2)) {
            assertTrue(
                context.reports().stream()
                    .anyMatch(r ->
                        r.type() == ExecutionReportType.FULL_FILL && r.intentId().equals("rearm")));
            var modification =
                new TargetModification(
                    "target:rearm",
                    PROFILE,
                    "rearm",
                    CONTRACT,
                    new java.math.BigDecimal("21504.75"),
                    W2,
                    "actual-fill 2R target");
            var outcome =
                new StrategyOutcome(
                    List.of(), List.of(), List.of(), List.of(), List.of(modification));
            return new StrategyEvaluationBatch(
                W2,
                List.of(new ProfileEvaluation(PROFILE, outcome)),
                new ArbitrationResult(List.of()),
                List.of());
          }
          return emptyBatch(watermark);
        });
    BacktestResult result =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent), source(bars), new PassthroughBarAggregation(), port);
    assertEquals(1, result.trades().size());
    assertEquals("TARGET_EXIT", result.trades().getFirst().exitReason());
    assertEquals(new java.math.BigDecimal("21504.75"), result.trades().getFirst().exitPrice());
    assertTrue(result.events().stream().anyMatch(e -> e.type().equals("TARGET_MODIFIED")));
    assertTrue(
        result.orders().stream()
            .anyMatch(o ->
                o.role() == com.melg.trading.core.backtesting.OrderRole.PROTECTIVE_TARGET
                    && o.price().compareTo(new java.math.BigDecimal("21504.75")) == 0));
  }

  @Test
  void delayedPublishedSnapshotDoesNotFillOnEarlierIntervals(@TempDir Path root) throws Exception {
    Path parent = Files.createDirectories(root.resolve("delayed"));
    Instant published = W1.plusSeconds(180);
    Instant w4 = W1.plusSeconds(180);
    Instant w5 = W1.plusSeconds(240);
    List<CandleBar> bars =
        List.of(
            bar(W1, "21499.00", "21499.00", "21499.00", "21499.00", published),
            bar(W2, "21499.00", "22000.00", "21498.00", "21999.00"),
            bar(W3, "21499.00", "22000.00", "21498.00", "21999.00"),
            bar(w4, "21499.00", "22000.00", "21498.00", "21999.00"),
            bar(w5, "21499.00", "21500.50", "21498.75", "21499.50"));
    ScriptedPort port =
        new ScriptedPort((analysis, context) -> {
          if (analysis.snapshot().watermark().equals(W1)) {
            TradeIntent intent =
                intent(
                    "delayed",
                    Direction.LONG,
                    "RESTING_STOP",
                    "21500.00",
                    "21498.00",
                    "21504.00",
                    W1,
                    W1.plusSeconds(3600));
            return selectedBatch(analysis.snapshot(), List.of(new ProfileIntent(PROFILE, intent)));
          }
          return emptyBatch(analysis.snapshot().watermark());
        });
    BacktestResult result =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(request(parent), source(bars), new PassthroughBarAggregation(), port);
    assertEquals(1, result.fills().size());
    assertEquals(w5, result.fills().getFirst().intervalEnd());
    assertEquals(new java.math.BigDecimal("21500.25"), result.fills().getFirst().fillPrice());
    assertEquals(published, result.orders().getFirst().submittedAt());
    assertEquals(published, result.orders().getFirst().availableAt());
  }

  @Test
  void emptySourceAndAlreadyWrappedFailureAreHandled(@TempDir Path root) throws Exception {
    Path emptyParent = Files.createDirectories(root.resolve("empty"));
    ScriptedPort emptyPort =
        new ScriptedPort((analysis, context) -> emptyBatch(analysis.snapshot().watermark()));
    BacktestResult empty =
        new BacktestingEngine(new ReplayCoordinator())
            .execute(
                request(emptyParent),
                source(List.of()),
                new PassthroughBarAggregation(),
                emptyPort);
    assertEquals(0, empty.signalCount());
    assertEquals(0, empty.orderCount());
    assertTrue(Files.exists(empty.runDirectory().resolve("run-manifest.json")));

    Path wrappedParent = Files.createDirectories(root.resolve("wrapped"));
    ScriptedPort wrapped =
        new ScriptedPort((analysis, context) -> {
          throw new BacktestingException("already wrapped");
        });
    var failure =
        assertThrows(
            BacktestingException.class,
            () ->
                new BacktestingEngine(new ReplayCoordinator())
                    .execute(
                        request(wrappedParent),
                        source(List.of(bar(W1, "21499.00"))),
                        new PassthroughBarAggregation(),
                        wrapped));
    assertTrue(failure.getMessage().contains("already wrapped"), failure::getMessage);
    assertTrue(failure.getCause() instanceof BacktestingException);
  }

  @Test
  void malformedSnapshotAndUnknownArbitrationAreRejected(@TempDir Path root) throws Exception {
    Path runParent = Files.createDirectories(root.resolve("snapshot-run"));
    var run =
        new BacktestRun(
            request(runParent),
            new ScriptedPort((analysis, context) -> emptyBatch(analysis.snapshot().watermark())));
    Instant watermark = T0.plusSeconds(60);
    CandleBar valid = bar(watermark, "20000.00");
    CandleBar aggregate =
        new CandleBar(
            CONTRACT,
            Timeframe.MINUTE_5,
            watermark.minusSeconds(300),
            watermark,
            watermark,
            1,
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            1,
            false);
    CandleBar truncated =
        new CandleBar(
            CONTRACT,
            Timeframe.MINUTE_1,
            watermark.minusSeconds(60),
            watermark,
            watermark,
            1,
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            new java.math.BigDecimal("20000.00"),
            1,
            true);
    run.onSnapshot(BacktestingFixtures.snapshot(valid, aggregate, truncated));
    assertEquals(1, run.ledger().equityCurve().size());

    var malformedFailure =
        assertThrows(
            BacktestingException.class,
            () -> run.onSnapshot(BacktestingFixtures.snapshot(valid, valid)));
    assertTrue(
        malformedFailure.getMessage().contains("requires exactly one non-truncated 1m interval"),
        malformedFailure::getMessage);

    Path unknownParent = Files.createDirectories(root.resolve("unknown-arb"));
    ScriptedPort unknownArbitration =
        new ScriptedPort((analysis, context) ->
            new StrategyEvaluationBatch(
                analysis.snapshot().watermark(),
                List.of(),
                new ArbitrationResult(
                    List.of(
                        new ArbitrationDecision(
                            "missing", "missing-profile", ArbitrationStatus.SELECTED, "none"))),
                List.of()));
    var arbitrationFailure =
        assertThrows(
            BacktestingException.class,
            () ->
                new BacktestingEngine(new ReplayCoordinator())
                    .execute(
                        request(unknownParent),
                        source(List.of(bar(W1, "21499.00"))),
                        new PassthroughBarAggregation(),
                        unknownArbitration));
    assertTrue(
        arbitrationFailure.getMessage().contains("unknown intent"), arbitrationFailure::getMessage);
  }

  private static BarSource source(List<CandleBar> bars) {
    return () -> bars.stream();
  }

  private static StrategyEvaluationBatch emptyBatch(Instant watermark) {
    return new StrategyEvaluationBatch(
        watermark, List.of(), new ArbitrationResult(List.of()), List.of());
  }

  private static StrategyEvaluationBatch selectedBatch(
      MarketSnapshot snapshot, List<ProfileIntent> profileIntents) {
    var evaluations = new ArrayList<ProfileEvaluation>();
    var decisions = new ArrayList<ArbitrationDecision>();
    for (ProfileIntent item : profileIntents) {
      evaluations.add(
          new ProfileEvaluation(
              item.profileId(),
              new StrategyOutcome(List.of(), List.of(item.intent()), List.of(), List.of())));
      decisions.add(
          new ArbitrationDecision(
              item.intent().intentId(), item.profileId(), ArbitrationStatus.SELECTED, "selected"));
    }
    return new StrategyEvaluationBatch(
        snapshot.watermark(), evaluations, new ArbitrationResult(decisions), List.of());
  }

  private record ProfileIntent(String profileId, TradeIntent intent) {}

  private record EvaluationContext(
      Instant watermark, List<ExecutionReport> reports, Set<String> exposedContracts) {}

  private static final class ScriptedPort implements BacktestEvaluationPort {
    private final BiFunction<AnalysisBatch, EvaluationContext, StrategyEvaluationBatch> handler;

    ScriptedPort(BiFunction<AnalysisBatch, EvaluationContext, StrategyEvaluationBatch> handler) {
      this.handler = handler;
    }

    @Override
    public void onSnapshot(MarketSnapshot snapshot) {}

    @Override
    public AnalysisBatch analyze(MarketSnapshot snapshot) {
      return new AnalysisBatch(snapshot, List.of(), List.of());
    }

    @Override
    public StrategyEvaluationBatch evaluateStrategies(
        AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts) {
      return handler.apply(
          analysis,
          new EvaluationContext(
              analysis.snapshot().watermark(), List.copyOf(reports), Set.copyOf(exposedContracts)));
    }
  }
}
