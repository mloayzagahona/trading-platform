package com.melg.trading.core.backtesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TargetModification;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BacktestingContractsTest {
  private static final Instant TIME = Instant.parse("2026-03-09T14:00:00Z");
  private static final String HASH = "a".repeat(64);

  @Test
  void configurationValidatesAndRendersPathFreeCanonicalText() {
    var config = configuration(null);
    var text = config.canonicalText();
    assertTrue(text.contains("initialCapital=10000.00"));
    assertTrue(text.contains("maxRiskPerTrade=<none>"));
    assertTrue(text.contains("quantity=1"));
    assertEquals(text, configuration(null).canonicalText());
    assertEquals("10000.00", new BigDecimal("10000").setScale(2).toPlainString());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            configWith(b ->
                new BacktestConfiguration(
                    BigDecimal.ZERO,
                    b.quantity(),
                    b.maxPositionsPerInstrument(),
                    b.maxPendingEntriesPerInstrument(),
                    b.feePerContractPerSide(),
                    b.slippageTicksPerMarketOrStopFill(),
                    b.spreadTicks(),
                    b.priceReference(),
                    b.ambiguousExitPolicy(),
                    b.limitFillPolicy(),
                    b.endOfDataPolicy(),
                    b.conflictPolicy(),
                    b.maxRiskPerTrade())));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            configWith(b ->
                new BacktestConfiguration(
                    b.initialCapital(),
                    2,
                    2,
                    b.maxPendingEntriesPerInstrument(),
                    b.feePerContractPerSide(),
                    b.slippageTicksPerMarketOrStopFill(),
                    b.spreadTicks(),
                    b.priceReference(),
                    b.ambiguousExitPolicy(),
                    b.limitFillPolicy(),
                    b.endOfDataPolicy(),
                    b.conflictPolicy(),
                    b.maxRiskPerTrade())));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            configWith(b ->
                new BacktestConfiguration(
                    b.initialCapital(),
                    b.quantity(),
                    b.maxPositionsPerInstrument(),
                    b.maxPendingEntriesPerInstrument(),
                    new BigDecimal("-0.01"),
                    b.slippageTicksPerMarketOrStopFill(),
                    b.spreadTicks(),
                    b.priceReference(),
                    b.ambiguousExitPolicy(),
                    b.limitFillPolicy(),
                    b.endOfDataPolicy(),
                    b.conflictPolicy(),
                    b.maxRiskPerTrade())));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            configWith(b ->
                new BacktestConfiguration(
                    b.initialCapital(),
                    b.quantity(),
                    b.maxPositionsPerInstrument(),
                    b.maxPendingEntriesPerInstrument(),
                    b.feePerContractPerSide(),
                    b.slippageTicksPerMarketOrStopFill(),
                    b.spreadTicks(),
                    "WRONG",
                    b.ambiguousExitPolicy(),
                    b.limitFillPolicy(),
                    b.endOfDataPolicy(),
                    b.conflictPolicy(),
                    b.maxRiskPerTrade())));
  }

  @Test
  void instrumentFactsAndInputIdentitiesValidate() {
    var facts =
        new InstrumentFacts(
            "MNQ-SYNTHETIC", "MNQ", "NQ", new BigDecimal("0.25"), new BigDecimal("2.00"), "USD");
    assertEquals(new BigDecimal("0.25"), facts.tickSize());
    assertThrows(
        IllegalArgumentException.class,
        () -> new InstrumentFacts("", "MNQ", "NQ", BigDecimal.ONE, BigDecimal.ONE, "USD"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new InstrumentFacts("c", "MNQ", "NQ", BigDecimal.ZERO, BigDecimal.ONE, "USD"));
    var identities = new InputIdentities(HASH, HASH, HASH, "cal-v1");
    assertEquals("cal-v1", identities.calendarVersion());
    assertThrows(IllegalArgumentException.class, () -> new InputIdentities("bad", HASH, HASH, "v"));
    assertThrows(IllegalArgumentException.class, () -> new InputIdentities(HASH, HASH, HASH, " "));
  }

  @Test
  void requestProvenanceAndRiskDecisionValidate() {
    var request = request();
    assertEquals("MNQ-SYNTHETIC", request.instrument().contractId());
    assertEquals(List.of("profile"), request.provenance().enabledProfileIds());
    assertEquals(Map.of("k", "v"), request.provenance().capabilityBindings());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new BacktestRequest(
                request.configuration(),
                request.instrument(),
                request.inputIdentities(),
                " ",
                request.provenance(),
                request.resultsParent()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new RunProvenance(List.of(" "), List.of(), List.of(), Map.of(), "v"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new RunProvenance(List.of(), List.of(), List.of(), Map.of(" ", "v"), "v"));
    var accepted =
        new RiskDecision(
            "r1",
            "i1",
            "p",
            "MNQ-SYNTHETIC",
            TIME,
            RiskDecision.RiskStatus.ACCEPTED,
            "ACCEPTED",
            1,
            new BigDecimal("6.30"));
    assertTrue(accepted.approvedQuantity() > 0);
    var rejected =
        new RiskDecision(
            "r2",
            "i1",
            "p",
            "MNQ-SYNTHETIC",
            TIME,
            RiskDecision.RiskStatus.REJECTED,
            "EXPOSURE_LIMIT",
            0,
            BigDecimal.ZERO);
    assertEquals(RiskDecision.RiskStatus.REJECTED, rejected.status());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new RiskDecision(
                "r3",
                "i1",
                "p",
                "MNQ-SYNTHETIC",
                TIME,
                RiskDecision.RiskStatus.ACCEPTED,
                "ok",
                0,
                BigDecimal.ONE));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new RiskDecision(
                "r4",
                "i1",
                "p",
                "MNQ-SYNTHETIC",
                TIME,
                RiskDecision.RiskStatus.ACCEPTED,
                "ok",
                1,
                BigDecimal.ZERO));
  }

  @Test
  void orderFillAndReportRecordsValidate() {
    var order =
        new SimulatedOrder(
            "order:entry:i1",
            "i1",
            "r1",
            "p",
            "MNQ-SYNTHETIC",
            Direction.LONG,
            OrderRole.ENTRY,
            OrderType.STOP,
            1,
            new BigDecimal("21500.00"),
            TIME,
            TIME,
            TIME.plusSeconds(120),
            null,
            OrderStatus.PENDING,
            null,
            null,
            List.of("e1"),
            new BigDecimal("6.30"));
    assertEquals("order:entry:i1", order.orderId());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SimulatedOrder(
                "",
                "i",
                "r",
                "p",
                "c",
                Direction.LONG,
                OrderRole.ENTRY,
                OrderType.MARKET,
                1,
                null,
                TIME,
                TIME,
                null,
                null,
                OrderStatus.PENDING,
                null,
                null,
                List.of(),
                null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SimulatedOrder(
                "o",
                "i",
                "r",
                "p",
                "c",
                Direction.LONG,
                OrderRole.ENTRY,
                OrderType.STOP,
                1,
                null,
                TIME,
                TIME,
                null,
                null,
                OrderStatus.PENDING,
                null,
                null,
                List.of(),
                null));
    var fill =
        new Fill(
            "f1",
            "order:entry:i1",
            "i1",
            "r1",
            "p",
            "MNQ-SYNTHETIC",
            Direction.LONG,
            OrderRole.ENTRY,
            1,
            new BigDecimal("21500.25"),
            new BigDecimal("21500.00"),
            new BigDecimal("0.50"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            TIME,
            TIME.minusSeconds(60),
            TIME,
            "STOP");
    assertEquals(new BigDecimal("0.50"), fill.slippageAmount());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Fill(
                "f",
                "o",
                "i",
                "r",
                "p",
                "c",
                Direction.LONG,
                OrderRole.ENTRY,
                0,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                TIME,
                TIME,
                TIME,
                "x"));
  }

  @Test
  void ledgerTradeOpenPositionMetricsEquityAndJournalRecordsValidate() {
    var snapshot =
        new LedgerSnapshot(
            TIME,
            new BigDecimal("9999.35"),
            BigDecimal.ZERO,
            new BigDecimal("-2.00"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            new BigDecimal("9997.35"),
            1);
    assertEquals(1, snapshot.openPositions());
    var open =
        new OpenPosition(
            "i1",
            "r1",
            "p",
            "MNQ-SYNTHETIC",
            Direction.LONG,
            1,
            TIME,
            new BigDecimal("21500.25"),
            new BigDecimal("6.30"),
            new BigDecimal("21498.00"),
            new BigDecimal("21504.00"),
            TIME,
            new BigDecimal("21499.25"),
            new BigDecimal("-2.00"),
            new BigDecimal("0.65"),
            "order:entry:i1",
            "f1",
            List.of("e1"));
    assertEquals(new BigDecimal("0.65"), open.entryCostsPaid());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new OpenPosition(
                "i",
                "r",
                "p",
                "c",
                Direction.LONG,
                0,
                TIME,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                TIME,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "o",
                "f",
                List.of()));
    var trade =
        new TradeRecord(
            "t1",
            "i1",
            "r1",
            "p",
            "MNQ-SYNTHETIC",
            Direction.LONG,
            1,
            "f1",
            "f2",
            TIME,
            TIME.plusSeconds(60),
            new BigDecimal("21500.25"),
            new BigDecimal("21498.75"),
            new BigDecimal("6.30"),
            new BigDecimal("-3.00"),
            new BigDecimal("0.80"),
            new BigDecimal("0.50"),
            new BigDecimal("1.00"),
            new BigDecimal("-4.30"),
            "MANAGEMENT_EXIT",
            null);
    assertEquals(new BigDecimal("-4.30"), trade.netPnl());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TradeRecord(
                "t",
                "i",
                "r",
                "p",
                "c",
                Direction.LONG,
                0,
                "f1",
                "f2",
                TIME,
                TIME,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "x",
                null));
    var metrics =
        new BacktestMetrics(
            1,
            new BigDecimal("-3.00"),
            new BigDecimal("-4.30"),
            BigDecimal.ZERO,
            null,
            BigDecimal.ZERO,
            null,
            new BigDecimal("-0.682540"),
            null,
            new BigDecimal("4.30"),
            new BigDecimal("0.0430"),
            new BigDecimal("0.80"),
            new BigDecimal("0.50"),
            new BigDecimal("1.00"),
            new BigDecimal("9995.70"),
            new BigDecimal("9995.70"),
            null);
    assertEquals(1, metrics.closedTradeCount());
    var point =
        new EquityPoint(
            TIME,
            new BigDecimal("9999.35"),
            BigDecimal.ZERO,
            new BigDecimal("-2.00"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            new BigDecimal("9997.35"),
            new BigDecimal("10000.00"),
            new BigDecimal("2.65"),
            new BigDecimal("0.0265"),
            1);
    assertEquals(1, point.openPositions());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new EquityPoint(
                TIME,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                -1));
    var event = new JournalEvent(1, TIME, 2, "ENTRY_FILLED", "p", "c", "i", "o", "detail");
    assertEquals(1, event.sequence());
    assertThrows(
        IllegalArgumentException.class,
        () -> new JournalEvent(0, TIME, 2, "X", null, null, null, null, null));
    assertThrows(
        IllegalArgumentException.class,
        () -> new JournalEvent(1, TIME, 9, "X", null, null, null, null, null));
    var result =
        new BacktestResult(
            Path.of("results/run-0001"),
            HASH,
            1,
            0,
            1,
            metrics,
            List.of(),
            List.of(),
            List.of(trade),
            open,
            List.of(point),
            List.of(event));
    assertEquals(HASH, result.canonicalHash());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new BacktestResult(
                Path.of("x"),
                "bad",
                0,
                0,
                0,
                metrics,
                List.of(),
                List.of(),
                List.of(),
                null,
                List.of(),
                List.of()));
  }

  @Test
  void targetModificationAndStrategyOutcomeFourArgCompatibility() {
    var modification =
        new TargetModification(
            "target:i1",
            "p",
            "i1",
            "MNQ-SYNTHETIC",
            new BigDecimal("21504.75"),
            TIME,
            "actual-fill 2R target");
    assertEquals(new BigDecimal("21504.75"), modification.targetPrice());
    assertThrows(
        IllegalArgumentException.class,
        () -> new TargetModification(" ", "p", "i", "c", BigDecimal.ONE, TIME, "r"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TargetModification("m", "p", "i", "c", BigDecimal.ZERO, TIME, "r"));
    var outcome =
        new com.melg.trading.core.strategy.StrategyOutcome(
            List.of(
                new StrategyDecision(
                    "d1",
                    TIME,
                    "p",
                    StrategyState.IDLE,
                    StrategyState.DONE,
                    "X",
                    "r",
                    List.of(),
                    null)),
            List.of(),
            List.of(
                new ProtectiveRequest(
                    "pr", "p", "c", ProtectiveAction.EXIT_POSITION, "i", TIME, "r")),
            List.of());
    assertTrue(outcome.targetModifications().isEmpty());
    assertTrue(
        com.melg.trading.core.strategy.StrategyOutcome.empty().targetModifications().isEmpty());
    var withMod =
        new com.melg.trading.core.strategy.StrategyOutcome(
            List.of(), List.of(), List.of(), List.of(), List.of(modification));
    assertEquals(1, withMod.targetModifications().size());
    var report =
        new ExecutionReport(
            "r", "i", "c", ExecutionReportType.CANCEL_ACKNOWLEDGED, null, 0, "x", TIME);
    assertEquals("r", report.reportId());
  }

  private static BacktestConfiguration configuration(BigDecimal cap) {
    return new BacktestConfiguration(
        new BigDecimal("10000.00"),
        1,
        1,
        1,
        new BigDecimal("0.40"),
        1,
        1,
        BacktestConfiguration.TRADE_PRICE_PROXY,
        BacktestConfiguration.STOP_FIRST,
        BacktestConfiguration.STRICT_TRADE_THROUGH,
        BacktestConfiguration.MARK_OPEN_AND_FLAG,
        BacktestConfiguration.REJECT_OPPOSING,
        cap);
  }

  private static BacktestConfiguration configWith(
      java.util.function.Function<BacktestConfiguration, BacktestConfiguration> mapper) {
    return mapper.apply(configuration(null));
  }

  private static BacktestRequest request() {
    return new BacktestRequest(
        configuration(null),
        new InstrumentFacts(
            "MNQ-SYNTHETIC", "MNQ", "NQ", new BigDecimal("0.25"), new BigDecimal("2.00"), "USD"),
        new InputIdentities(HASH, HASH, HASH, "cal-v1"),
        "semantic=1",
        new RunProvenance(
            List.of("profile"), List.of("2"), List.of("1"), Map.of("k", "v"), "0.1.0"),
        Path.of("results"));
  }
}
