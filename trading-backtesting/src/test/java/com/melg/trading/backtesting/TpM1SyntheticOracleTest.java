package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.bar;
import static com.melg.trading.backtesting.BacktestingFixtures.config;
import static com.melg.trading.backtesting.BacktestingFixtures.instrument;
import static com.melg.trading.backtesting.BacktestingFixtures.intent;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.Fill;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.OrderType;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.backtesting.TradeRecord;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** TP-M1 section 8.1 synthetic simulator oracle with exact known-answer prices and costs. */
class TpM1SyntheticOracleTest {
  @Test
  void section81OracleMatchesKnownAnswerPricesCostsAndEligibility() {
    BacktestConfiguration config = config();
    InstrumentFacts instrument = instrument();
    assertEquals(new BigDecimal("0.25"), instrument.tickSize());
    assertEquals(new BigDecimal("2.00"), instrument.pointValue());
    assertEquals(1, config.quantity());

    TradingLedger ledger = new TradingLedger(config, instrument);
    RiskManager risk = new RiskManager(config, instrument);
    EventJournal journal = new EventJournal();
    ExecutionSimulator simulator = new ExecutionSimulator(config, instrument, ledger, journal);

    TradeIntent intent =
        intent(
            "oracle",
            Direction.LONG,
            RiskManager.RESTING_STOP,
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision decision =
        risk.validate(intent, BacktestingFixtures.PROFILE, T0, ledger, new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, decision.status());
    assertEquals(new BigDecimal("22.30"), decision.plannedRisk());
    assertEquals(new BigDecimal("22.30"), ledger.reservedRiskTotal());

    simulator.submitEntry(intent, decision, T0);
    SimulatedOrder submitted = simulator.orderRecords().getFirst();
    assertEquals(OrderRole.ENTRY, submitted.role());
    assertEquals(OrderType.STOP, submitted.type());
    assertEquals(new BigDecimal("20000.00"), submitted.price());
    assertEquals(T0, submitted.availableAt());
    assertEquals(OrderStatus.PENDING, submitted.status());

    // A bar that ended at the decision watermark cannot fill the resting stop retroactively.
    assertTrue(
        simulator
            .processInterval(bar(T0, "19999.75", "20005.00", "19999.00", "20000.50"), T0)
            .isEmpty());
    assertTrue(ledger.fills().isEmpty());
    assertFalse(ledger.hasOpenPosition());
    assertEquals(OrderStatus.PENDING, simulator.orderRecords().getFirst().status());

    Instant entryWatermark = T0.plusSeconds(60);
    var entryReports =
        simulator.processInterval(
            bar(entryWatermark, "19999.75", "20001.00", "19998.00", "20000.50"), entryWatermark);
    assertEquals(1, entryReports.size());
    assertEquals(ExecutionReportType.FULL_FILL, entryReports.getFirst().type());
    assertEquals(new BigDecimal("20000.25"), entryReports.getFirst().price());
    assertEquals(1, entryReports.getFirst().quantity());
    assertEquals(entryWatermark, entryReports.getFirst().reportedAt());
    assertEquals(1, ledger.fills().size());

    SimulatedOrder filledEntry = simulator.orderRecords().getFirst();
    assertEquals(OrderStatus.FILLED, filledEntry.status());
    assertEquals(entryWatermark, filledEntry.terminalAt());
    assertEquals("STOP", filledEntry.terminalReason());

    Fill entryFill = ledger.fills().getFirst();
    assertEquals(OrderRole.ENTRY, entryFill.role());
    assertEquals(new BigDecimal("20000.25"), entryFill.fillPrice());
    assertEquals(new BigDecimal("20000.00"), entryFill.modeledPrice());
    assertEquals(new BigDecimal("0.50"), entryFill.slippageAmount());
    assertEquals(new BigDecimal("0.40"), entryFill.fee());
    assertEquals(new BigDecimal("0.25"), entryFill.spreadCost());
    assertEquals("STOP", entryFill.reason());
    assertEquals(T0, entryFill.intervalStart());
    assertEquals(entryWatermark, entryFill.intervalEnd());
    assertEquals(entryWatermark, entryFill.watermark());

    SimulatedOrder stopOrder = order(simulator, OrderRole.PROTECTIVE_STOP);
    assertEquals(OrderType.STOP, stopOrder.type());
    assertEquals(new BigDecimal("19990.00"), stopOrder.price());
    assertEquals(OrderStatus.ACTIVE, stopOrder.status());
    assertEquals(entryWatermark, stopOrder.availableAt());
    assertEquals(entryWatermark, stopOrder.activeFrom());
    assertNull(stopOrder.terminalAt());

    SimulatedOrder initialTarget = order(simulator, OrderRole.PROTECTIVE_TARGET);
    assertEquals(OrderType.LIMIT, initialTarget.type());
    assertEquals(new BigDecimal("20020.00"), initialTarget.price());
    assertEquals(OrderStatus.PENDING, initialTarget.status());
    assertEquals(entryWatermark, initialTarget.availableAt());
    assertEquals(entryWatermark, initialTarget.activeFrom());

    BigDecimal actualFill = entryReports.getFirst().price();
    BigDecimal actualRisk = actualFill.subtract(new BigDecimal("19990.00"));
    assertEquals(new BigDecimal("10.25"), actualRisk);
    BigDecimal actualFillTarget = actualFill.add(actualRisk.multiply(BigDecimal.valueOf(2)));
    assertEquals(new BigDecimal("20020.75"), actualFillTarget);
    simulator.applyTargetModification(
        new TargetModification(
            "target:oracle",
            BacktestingFixtures.PROFILE,
            intent.intentId(),
            BacktestingFixtures.CONTRACT,
            actualFillTarget,
            entryWatermark,
            "actual-fill 2R target"),
        entryWatermark);
    assertEquals(new BigDecimal("20020.75"), ledger.openPosition().targetPrice());
    SimulatedOrder modifiedTarget = order(simulator, OrderRole.PROTECTIVE_TARGET);
    assertEquals(new BigDecimal("20020.75"), modifiedTarget.price());
    assertEquals(OrderStatus.PENDING, modifiedTarget.status());
    assertEquals(entryWatermark, modifiedTarget.activeFrom());
    assertEquals(new BigDecimal("20000.25"), ledger.fills().getFirst().fillPrice());

    RiskDecision second =
        risk.validate(
            intent(
                "second",
                Direction.LONG,
                RiskManager.RESTING_STOP,
                "20010.00",
                "20000.00",
                "20030.00",
                entryWatermark,
                T0.plusSeconds(3600)),
            BacktestingFixtures.PROFILE,
            entryWatermark,
            ledger,
            new BigDecimal("20000.50"));
    assertEquals(RiskDecision.RiskStatus.REJECTED, second.status());
    assertEquals("EXPOSURE_LIMIT", second.reason());
    assertEquals(3, simulator.orderRecords().size());

    Instant exitWatermark = T0.plusSeconds(120);
    var exitReports =
        simulator.processInterval(
            bar(exitWatermark, "19989.75", "19989.75", "19989.00", "19989.25"), exitWatermark);
    assertEquals(1, exitReports.size());
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, exitReports.getFirst().type());
    assertEquals("STOP_EXIT", exitReports.getFirst().reason());
    assertEquals(new BigDecimal("19989.50"), exitReports.getFirst().price());
    assertEquals(1, exitReports.getFirst().quantity());
    assertEquals(exitWatermark, exitReports.getFirst().reportedAt());
    assertFalse(ledger.hasOpenPosition());

    SimulatedOrder filledStop = order(simulator, OrderRole.PROTECTIVE_STOP);
    assertEquals(OrderStatus.FILLED, filledStop.status());
    assertEquals(exitWatermark, filledStop.terminalAt());
    assertEquals("STOP_EXIT", filledStop.terminalReason());
    SimulatedOrder cancelledTarget = order(simulator, OrderRole.PROTECTIVE_TARGET);
    assertEquals(OrderStatus.CANCELLED_ON_FLAT, cancelledTarget.status());
    assertEquals(exitWatermark, cancelledTarget.terminalAt());
    assertEquals("CANCELLED_ON_FLAT", cancelledTarget.terminalReason());
    assertTrue(
        journal.events().stream()
            .anyMatch(e ->
                e.type().equals("PROTECTIVE_TARGET_ACTIVE")
                    && e.watermark().equals(exitWatermark)));
    assertTrue(journal.events().stream().noneMatch(e -> e.type().equals("AMBIGUITY_RESOLVED")));

    List<Fill> fills = ledger.fills();
    assertEquals(2, fills.size());
    Fill exitFill = fills.get(1);
    assertEquals(OrderRole.PROTECTIVE_STOP, exitFill.role());
    assertEquals(new BigDecimal("19989.50"), exitFill.fillPrice());
    assertEquals(new BigDecimal("19989.75"), exitFill.modeledPrice());
    assertEquals(new BigDecimal("0.50"), exitFill.slippageAmount());
    assertEquals(new BigDecimal("0.40"), exitFill.fee());
    assertEquals(new BigDecimal("0.25"), exitFill.spreadCost());
    assertEquals("STOP_GAP", exitFill.reason());
    assertEquals(entryWatermark, exitFill.intervalStart());
    assertEquals(exitWatermark, exitFill.intervalEnd());
    assertEquals(exitWatermark, exitFill.watermark());

    assertEquals(1, ledger.trades().size());
    TradeRecord trade = ledger.trades().getFirst();
    assertEquals(1, trade.quantity());
    assertEquals(new BigDecimal("20000.25"), trade.entryPrice());
    assertEquals(new BigDecimal("19989.50"), trade.exitPrice());
    assertEquals(new BigDecimal("22.30"), trade.plannedRisk());
    assertEquals(new BigDecimal("-21.50"), trade.grossPnl());
    assertEquals(new BigDecimal("0.80"), trade.fees());
    assertEquals(new BigDecimal("0.50"), trade.spreadCost());
    assertEquals(new BigDecimal("1.00"), trade.slippageCost());
    assertEquals(new BigDecimal("-22.80"), trade.netPnl());
    assertEquals(
        trade.grossPnl().subtract(trade.fees()).subtract(trade.spreadCost()), trade.netPnl());
    assertEquals("STOP_EXIT", trade.exitReason());
    assertNull(trade.ambiguityMarker());
    assertEquals(entryWatermark, trade.entryWatermark());
    assertEquals(exitWatermark, trade.exitWatermark());

    assertEquals(new BigDecimal("-22.80"), ledger.realizedNetPnl());
    assertEquals(new BigDecimal("0.80"), ledger.feesCumulative());
    assertEquals(new BigDecimal("0.50"), ledger.spreadCumulative());
    assertEquals(new BigDecimal("1.00"), ledger.slippageCumulative());
    assertEquals(new BigDecimal("9977.20"), ledger.cash());
    assertEquals(new BigDecimal("0.00"), ledger.reservedRiskTotal());

    // A later bar cannot reopen, re-fill, or rewrite the closed trade.
    var afterExit =
        simulator.processInterval(
            bar(exitWatermark.plusSeconds(60), "20000.00", "20030.00", "19975.00", "20010.00"),
            exitWatermark.plusSeconds(60));
    assertTrue(afterExit.isEmpty());
    assertEquals(2, ledger.fills().size());
    assertEquals(1, ledger.trades().size());
    assertEquals(trade, ledger.trades().getFirst());
    assertEquals(new BigDecimal("9977.20"), ledger.cash());
  }

  private static SimulatedOrder order(ExecutionSimulator simulator, OrderRole role) {
    return simulator.orderRecords().stream()
        .filter(o -> o.role() == role)
        .findFirst()
        .orElseThrow();
  }
}
