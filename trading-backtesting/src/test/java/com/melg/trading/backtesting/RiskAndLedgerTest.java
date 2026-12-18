package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.config;
import static com.melg.trading.backtesting.BacktestingFixtures.instrument;
import static com.melg.trading.backtesting.BacktestingFixtures.intent;
import static com.melg.trading.backtesting.BacktestingFixtures.longMarket;
import static com.melg.trading.backtesting.BacktestingFixtures.longStop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.backtesting.TradeRecord;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class RiskAndLedgerTest {
  @Test
  void plannedRiskMatchesPocAndFixtureCalculations() {
    var ledger = new TradingLedger(config(), instrument());
    var risk = new RiskManager(config(), instrument());
    TradeIntent poc = longMarket("poc", "20000.00", "19990.00", "20020.00");
    assertEquals(new BigDecimal("22.30"), risk.plannedRisk(poc));
    TradeIntent ttfm = longStop("ttfm");
    assertEquals(new BigDecimal("6.30"), risk.plannedRisk(ttfm));
    TradeIntent limit =
        intent(
            "limit",
            Direction.LONG,
            RiskManager.RESTING_LIMIT,
            "21500.00",
            "21498.00",
            "21504.00",
            T0,
            T0.plusSeconds(3600));
    assertEquals(new BigDecimal("5.80"), risk.plannedRisk(limit));

    var accepted =
        risk.validate(poc, BacktestingFixtures.PROFILE, T0, ledger, new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, accepted.status());
    assertEquals(new BigDecimal("22.30"), accepted.plannedRisk());
    assertTrue(ledger.isExposed(BacktestingFixtures.CONTRACT));
    assertEquals(new BigDecimal("22.30"), ledger.reservedRiskTotal());
    assertEquals(new BigDecimal("9977.70"), ledger.availableRisk(new BigDecimal("20000.00")));
  }

  @Test
  void riskRejectionsCoverAllStableReasons() {
    var ledger = new TradingLedger(config(), instrument());
    var risk = new RiskManager(config(), instrument());
    assertReason(risk, ledger, longMarket("1", "20000.00", "19990.00", "20020.00"));
    // duplicate intent id
    var duplicate =
        risk.validate(
            longMarket("1", "20000.00", "19990.00", "20020.00"),
            "p",
            T0,
            ledger,
            new BigDecimal("20000.00"));
    assertEquals("DUPLICATE_INTENT", duplicate.reason());

    var unknownPolicy =
        intent(
            "2",
            Direction.LONG,
            "BOGUS",
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(300));
    assertEquals(
        "UNSUPPORTED_ENTRY_POLICY",
        risk.validate(unknownPolicy, "p", T0, ledger, new BigDecimal("20000.00")).reason());
    var wrongContract =
        new com.melg.trading.core.strategy.TradeIntent(
            "3",
            "p",
            "OTHER",
            Direction.LONG,
            "MARKET",
            new BigDecimal("20000.00"),
            new BigDecimal("19990.00"),
            new BigDecimal("20020.00"),
            1,
            T0,
            T0.plusSeconds(300),
            "s",
            List.of());
    assertEquals(
        "CONTRACT_MISMATCH",
        risk.validate(
                wrongContract,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var wrongQty =
        new com.melg.trading.core.strategy.TradeIntent(
            "4",
            "p",
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            "MARKET",
            new BigDecimal("20000.00"),
            new BigDecimal("19990.00"),
            new BigDecimal("20020.00"),
            2,
            T0,
            T0.plusSeconds(300),
            "s",
            List.of());
    assertEquals(
        "QUANTITY_MISMATCH",
        risk.validate(
                wrongQty,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var offTick =
        intent(
            "5",
            Direction.LONG,
            "MARKET",
            "20000.10",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(300));
    assertEquals(
        "OFF_TICK_PRICE",
        risk.validate(
                offTick,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var futureAvail =
        intent(
            "6",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0.plusSeconds(60),
            T0.plusSeconds(300));
    assertEquals(
        "INTENT_NOT_AVAILABLE",
        risk.validate(
                futureAvail,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var expired =
        intent(
            "7",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0.minusSeconds(60),
            T0);
    assertEquals(
        "EXPIRED_INTENT",
        risk.validate(
                expired,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());

    var fresh = new TradingLedger(config(), instrument());
    var first =
        risk.validate(
            longMarket("8", "20000.00", "19990.00", "20020.00"),
            "p",
            T0,
            fresh,
            new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, first.status());
    var occupied =
        risk.validate(
            longMarket("9", "20000.00", "19990.00", "20020.00"),
            "p",
            T0,
            fresh,
            new BigDecimal("20000.00"));
    assertEquals("EXPOSURE_LIMIT", occupied.reason());

    var capped = new RiskManager(config(new BigDecimal("1.00")), instrument());
    var capRejected =
        capped.validate(
            longMarket("10", "20000.00", "19990.00", "20020.00"),
            "p",
            T0,
            new TradingLedger(config(new BigDecimal("1.00")), instrument()),
            new BigDecimal("20000.00"));
    assertEquals("RISK_CAP_EXCEEDED", capRejected.reason());

    var poor = new TradingLedger(config(), instrument());
    // illiquid equity below planned risk via tiny initial-capital config not available; use
    // zero-equity ledger through large loss? Use direct config with 1.00 capital.
    var tiny =
        new BacktestConfiguration(
            new BigDecimal("1.00"),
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
            null);
    var tinyRisk = new RiskManager(tiny, instrument());
    assertEquals(
        "INSUFFICIENT_RISK_CAPACITY",
        tinyRisk
            .validate(
                longMarket("11", "20000.00", "19990.00", "20020.00"),
                "p",
                T0,
                new TradingLedger(tiny, instrument()),
                new BigDecimal("20000.00"))
            .reason());
    assertFalse(poor.isExposed(BacktestingFixtures.CONTRACT));
  }

  @Test
  void riskRejectsOffTickStopOrTargetAndAcceptsRiskBelowConfiguredCap() {
    var risk = new RiskManager(config(), instrument());
    var offTickStop =
        intent(
            "off-stop",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.10",
            "20020.00",
            T0,
            T0.plusSeconds(300));
    assertEquals(
        "OFF_TICK_PRICE",
        risk.validate(
                offTickStop,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var offTickTarget =
        intent(
            "off-target",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.10",
            T0,
            T0.plusSeconds(300));
    assertEquals(
        "OFF_TICK_PRICE",
        risk.validate(
                offTickTarget,
                "p",
                T0,
                new TradingLedger(config(), instrument()),
                new BigDecimal("20000.00"))
            .reason());
    var cappedConfig = config(new BigDecimal("100.00"));
    var accepted =
        new RiskManager(cappedConfig, instrument())
            .validate(
                longMarket("under-cap", "20000.00", "19990.00", "20020.00"),
                "p",
                T0,
                new TradingLedger(cappedConfig, instrument()),
                new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, accepted.status());
    assertEquals(new BigDecimal("22.30"), accepted.plannedRisk());
  }

  @Test
  void reservationReleaseAndFillTransferAreExactlyOnce() {
    var ledger = new TradingLedger(config(), instrument());
    var risk = new RiskManager(config(), instrument());
    var decision = risk.validate(longStop("transfer"), "p", T0, ledger, new BigDecimal("21499.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, decision.status());
    assertEquals(new BigDecimal("6.30"), ledger.reservedRiskTotal());
    WorkingOrder order =
        new WorkingOrder(
            RiskManager.entryOrderId("transfer"),
            "transfer",
            decision.decisionId(),
            "p",
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.ENTRY,
            com.melg.trading.core.backtesting.OrderType.STOP,
            1,
            new BigDecimal("21500.00"),
            new BigDecimal("21498.00"),
            new BigDecimal("21504.00"),
            null,
            T0,
            T0,
            T0.plusSeconds(3600),
            null,
            com.melg.trading.core.backtesting.OrderStatus.PENDING,
            List.of("e1"),
            decision.plannedRisk());
    var fill =
        ledger.applyEntryFill(
            order,
            new BigDecimal("21500.25"),
            new BigDecimal("21500.00"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "f1",
            "STOP");
    assertEquals(new BigDecimal("21500.25"), fill.fillPrice());
    assertEquals(new BigDecimal("6.30"), ledger.reservedRiskTotal());
    assertTrue(ledger.hasOpenPosition());
    var exitOrder =
        new WorkingOrder(
            "order:stop:" + "transfer",
            "transfer",
            decision.decisionId(),
            "p",
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.PROTECTIVE_STOP,
            com.melg.trading.core.backtesting.OrderType.STOP,
            0 + 1,
            new BigDecimal("21498.00"),
            null,
            null,
            null,
            T0.plusSeconds(60),
            T0.plusSeconds(60),
            null,
            T0.plusSeconds(60),
            com.melg.trading.core.backtesting.OrderStatus.ACTIVE,
            List.of("e1"),
            decision.plannedRisk());
    var exit =
        ledger.applyExitFill(
            exitOrder,
            new BigDecimal("21498.75"),
            new BigDecimal("21499.00"),
            T0.plusSeconds(120),
            T0.plusSeconds(60),
            T0.plusSeconds(120),
            "f2",
            "STOP",
            "STOP_EXIT",
            null,
            new BigDecimal("21498.00"),
            new BigDecimal("21504.00"));
    assertEquals(new BigDecimal("0.50"), exit.slippageAmount());
    assertTrue(ledger.trades().size() == 1);
    TradeRecord trade = ledger.trades().getFirst();
    assertEquals(new BigDecimal("-4.30"), trade.netPnl());
    assertEquals(new BigDecimal("6.30"), trade.plannedRisk());
    assertEquals(new BigDecimal("9995.70"), ledger.cash());
    assertFalse(ledger.hasOpenPosition());
    assertEquals(new BigDecimal("0.00"), ledger.reservedRiskTotal());
    var duplicateRelease = ledger.releaseReservation(order.orderId);
    assertFalse(duplicateRelease);
    assertThrows(
        IllegalStateException.class,
        () ->
            ledger.applyExitFill(
                exitOrder,
                new BigDecimal("21498.75"),
                new BigDecimal("21499.00"),
                T0.plusSeconds(120),
                T0.plusSeconds(60),
                T0.plusSeconds(120),
                "f3",
                "STOP",
                "STOP_EXIT",
                null,
                BigDecimal.ONE,
                BigDecimal.ONE));
  }

  @Test
  void ledgerMarksEquityAndMetricsHandleUndefinedValues() throws Exception {
    var ledger = new TradingLedger(config(), instrument());
    var risk = new RiskManager(config(), instrument());
    var decision = risk.validate(longStop("marks"), "p", T0, ledger, new BigDecimal("21499.00"));
    var entry =
        new WorkingOrder(
            RiskManager.entryOrderId("marks"),
            "marks",
            decision.decisionId(),
            "p",
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.ENTRY,
            com.melg.trading.core.backtesting.OrderType.STOP,
            1,
            new BigDecimal("21500.00"),
            new BigDecimal("21498.00"),
            new BigDecimal("21504.00"),
            null,
            T0,
            T0,
            T0.plusSeconds(3600),
            null,
            com.melg.trading.core.backtesting.OrderStatus.PENDING,
            List.of("e1"),
            decision.plannedRisk());
    ledger.applyEntryFill(
        entry,
        new BigDecimal("21500.25"),
        new BigDecimal("21500.00"),
        T0.plusSeconds(60),
        T0,
        T0.plusSeconds(60),
        "f1",
        "STOP");
    assertTrue(ledger.isExposed(BacktestingFixtures.CONTRACT));
    assertFalse(ledger.isExposed("OTHER"));
    EquityPoint point = ledger.mark(T0.plusSeconds(60), new BigDecimal("21499.25"));
    assertEquals(new BigDecimal("9997.35"), point.equity());
    assertEquals(new BigDecimal("0.0265"), point.drawdownPercent());
    assertTrue(point.openPositions() == 1);
    var openSnapshot = ledger.snapshot();
    assertEquals(1, openSnapshot.openPositions());
    assertEquals(point.watermark(), openSnapshot.watermark());
    assertEquals(point.equity(), openSnapshot.equity());
    var metrics =
        MetricsCalculator.calculate(
            config(), List.of(), List.of(point), ledger.openPosition(), ledger);
    assertEquals(0, metrics.closedTradeCount());
    assertEquals("NO_CLOSED_TRADES", metrics.winRateNullReason());
    assertEquals("NO_CLOSED_TRADES", metrics.profitFactorNullReason());
    assertEquals("NO_CLOSED_TRADES", metrics.netExpectancyNullReason());
    assertEquals(new BigDecimal("9997.35"), metrics.finalEquity());

    var empty = new TradingLedger(config(), instrument());
    var emptyMetrics = MetricsCalculator.calculate(config(), List.of(), List.of(), null, empty);
    assertEquals(new BigDecimal("10000.00"), emptyMetrics.finalEquity());
    assertEquals(0, emptyMetrics.closedTradeCount());
    var snapshot = empty.snapshot();
    assertEquals(0, snapshot.openPositions());
    assertEquals(new BigDecimal("10000.00"), snapshot.equity());
    empty.applyEntryFill(
        entry,
        new BigDecimal("21500.25"),
        new BigDecimal("21500.00"),
        T0.plusSeconds(60),
        T0,
        T0.plusSeconds(60),
        "f1",
        "STOP");
    assertThrows(
        IllegalStateException.class,
        () ->
            empty.applyEntryFill(
                entry,
                new BigDecimal("21500.25"),
                new BigDecimal("21500.00"),
                T0.plusSeconds(60),
                T0,
                T0.plusSeconds(60),
                "f1",
                "STOP"));
  }

  @Test
  void metricsNoLosingTradesIsNullWithReason() {
    var ledger = new TradingLedger(config(), instrument());
    var risk = new RiskManager(config(), instrument());
    var decision = risk.validate(longStop("win"), "p", T0, ledger, new BigDecimal("21499.00"));
    var entry = order(decision, "win");
    ledger.applyEntryFill(
        entry,
        new BigDecimal("21500.00"),
        new BigDecimal("21500.00"),
        T0.plusSeconds(60),
        T0,
        T0.plusSeconds(60),
        "f1",
        "STOP");
    var stop = order(decision, "win");
    stop.terminate(
        com.melg.trading.core.backtesting.OrderStatus.FILLED, T0.plusSeconds(120), "TARGET_EXIT");
    var fill =
        ledger.applyExitFill(
            new WorkingOrder(
                "order:target:win",
                "win",
                decision.decisionId(),
                "p",
                BacktestingFixtures.CONTRACT,
                Direction.LONG,
                com.melg.trading.core.backtesting.OrderRole.PROTECTIVE_TARGET,
                com.melg.trading.core.backtesting.OrderType.LIMIT,
                1,
                new BigDecimal("21504.00"),
                null,
                null,
                null,
                T0,
                T0,
                null,
                T0,
                com.melg.trading.core.backtesting.OrderStatus.ACTIVE,
                List.of("e1"),
                decision.plannedRisk()),
            new BigDecimal("21504.00"),
            new BigDecimal("21504.00"),
            T0.plusSeconds(120),
            T0.plusSeconds(60),
            T0.plusSeconds(120),
            "f2",
            "TARGET",
            "TARGET_EXIT",
            null,
            new BigDecimal("21498.00"),
            new BigDecimal("21504.00"));
    assertTrue(fill.fillPrice().signum() > 0);
    var metrics = MetricsCalculator.calculate(config(), ledger.trades(), List.of(), null, ledger);
    assertEquals(new BigDecimal("1.000000"), metrics.winRate());
    assertEquals("NO_LOSING_TRADES", metrics.profitFactorNullReason());
    org.junit.jupiter.api.Assertions.assertNull(metrics.profitFactor());
  }

  @Test
  void fineTickPricesKeepTickPrecisionWhileMoneyRoundsToCents() {
    var fine =
        new InstrumentFacts(
            "FINE", "FINE", "TEST", new BigDecimal("0.005"), new BigDecimal("2.00"), "USD");
    var config =
        new BacktestConfiguration(
            new BigDecimal("10000.00"),
            1,
            1,
            1,
            new BigDecimal("0.00"),
            1,
            0,
            BacktestConfiguration.TRADE_PRICE_PROXY,
            BacktestConfiguration.STOP_FIRST,
            BacktestConfiguration.STRICT_TRADE_THROUGH,
            BacktestConfiguration.MARK_OPEN_AND_FLAG,
            BacktestConfiguration.REJECT_OPPOSING,
            null);
    var ledger = new TradingLedger(config, fine);
    var risk = new RiskManager(config, fine);
    TradeIntent intent =
        new TradeIntent(
            "fine",
            "p",
            "FINE",
            Direction.LONG,
            "MARKET",
            new BigDecimal("100.005"),
            new BigDecimal("99.995"),
            new BigDecimal("100.025"),
            1,
            T0,
            T0.plusSeconds(3600),
            "setup:fine",
            List.of("e1"));
    RiskDecision decision = risk.validate(intent, "p", T0, ledger, new BigDecimal("100.005"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, decision.status());
    assertEquals(new BigDecimal("0.04"), decision.plannedRisk());
    var entry =
        new WorkingOrder(
            RiskManager.entryOrderId("fine"),
            "fine",
            decision.decisionId(),
            "p",
            "FINE",
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.ENTRY,
            com.melg.trading.core.backtesting.OrderType.MARKET,
            1,
            new BigDecimal("100.005"),
            new BigDecimal("99.995"),
            new BigDecimal("100.025"),
            null,
            T0,
            T0,
            T0.plusSeconds(3600),
            null,
            com.melg.trading.core.backtesting.OrderStatus.PENDING,
            List.of("e1"),
            decision.plannedRisk());
    var entryFill =
        ledger.applyEntryFill(
            entry,
            new BigDecimal("100.010"),
            new BigDecimal("100.005"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "f1",
            "MARKET");
    assertEquals(new BigDecimal("100.010"), entryFill.fillPrice());
    assertEquals(new BigDecimal("100.005"), entryFill.modeledPrice());
    assertEquals(new BigDecimal("100.010"), ledger.openPosition().entryPrice());
    assertEquals(new BigDecimal("0.01"), entryFill.slippageAmount());
    var stopOrder =
        new WorkingOrder(
            "order:stop:fine",
            "fine",
            decision.decisionId(),
            "p",
            "FINE",
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.PROTECTIVE_STOP,
            com.melg.trading.core.backtesting.OrderType.STOP,
            1,
            new BigDecimal("99.995"),
            null,
            null,
            null,
            T0.plusSeconds(60),
            T0.plusSeconds(60),
            null,
            T0.plusSeconds(60),
            com.melg.trading.core.backtesting.OrderStatus.ACTIVE,
            List.of("e1"),
            decision.plannedRisk());
    var exitFill =
        ledger.applyExitFill(
            stopOrder,
            new BigDecimal("99.990"),
            new BigDecimal("99.995"),
            T0.plusSeconds(120),
            T0.plusSeconds(60),
            T0.plusSeconds(120),
            "f2",
            "STOP",
            "STOP_EXIT",
            null,
            new BigDecimal("99.995"),
            new BigDecimal("100.025"));
    assertEquals(new BigDecimal("99.990"), exitFill.fillPrice());
    TradeRecord trade = ledger.trades().getFirst();
    assertEquals(new BigDecimal("100.010"), trade.entryPrice());
    assertEquals(new BigDecimal("99.990"), trade.exitPrice());
    assertEquals(new BigDecimal("-0.04"), trade.grossPnl());
  }

  @Test
  void oddCentSpreadIsAllocatedExactlyAcrossEntryAndExit() {
    var odd =
        new InstrumentFacts(
            "ODD", "ODD", "TEST", new BigDecimal("0.01"), new BigDecimal("1.00"), "USD");
    assertEquals(new BigDecimal("0.03"), Monetary.spreadTotal(odd, 3, 1));
    assertEquals(new BigDecimal("0.02"), Monetary.entrySpreadShare(odd, 3, 1));
    assertEquals(
        new BigDecimal("0.01"), Monetary.exitSpreadShare(odd, 3, 1, new BigDecimal("0.02")));
    var config =
        new BacktestConfiguration(
            new BigDecimal("10000.00"),
            1,
            1,
            1,
            new BigDecimal("0.00"),
            0,
            3,
            BacktestConfiguration.TRADE_PRICE_PROXY,
            BacktestConfiguration.STOP_FIRST,
            BacktestConfiguration.STRICT_TRADE_THROUGH,
            BacktestConfiguration.MARK_OPEN_AND_FLAG,
            BacktestConfiguration.REJECT_OPPOSING,
            null);
    var ledger = new TradingLedger(config, odd);
    var risk = new RiskManager(config, odd);
    TradeIntent intent =
        new TradeIntent(
            "odd",
            "p",
            "ODD",
            Direction.LONG,
            "MARKET",
            new BigDecimal("1.00"),
            new BigDecimal("0.99"),
            new BigDecimal("1.03"),
            1,
            T0,
            T0.plusSeconds(3600),
            "setup:odd",
            List.of("e1"));
    RiskDecision decision = risk.validate(intent, "p", T0, ledger, new BigDecimal("1.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, decision.status());
    assertEquals(new BigDecimal("0.04"), decision.plannedRisk());
    var entry =
        new WorkingOrder(
            RiskManager.entryOrderId("odd"),
            "odd",
            decision.decisionId(),
            "p",
            "ODD",
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.ENTRY,
            com.melg.trading.core.backtesting.OrderType.MARKET,
            1,
            new BigDecimal("1.00"),
            new BigDecimal("0.99"),
            new BigDecimal("1.03"),
            null,
            T0,
            T0,
            T0.plusSeconds(3600),
            null,
            com.melg.trading.core.backtesting.OrderStatus.PENDING,
            List.of("e1"),
            decision.plannedRisk());
    var entryFill =
        ledger.applyEntryFill(
            entry,
            new BigDecimal("1.00"),
            new BigDecimal("1.00"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "f1",
            "MARKET");
    assertEquals(new BigDecimal("0.02"), entryFill.spreadCost());
    var target =
        new WorkingOrder(
            "order:target:odd",
            "odd",
            decision.decisionId(),
            "p",
            "ODD",
            Direction.LONG,
            com.melg.trading.core.backtesting.OrderRole.PROTECTIVE_TARGET,
            com.melg.trading.core.backtesting.OrderType.LIMIT,
            1,
            new BigDecimal("1.03"),
            null,
            null,
            null,
            T0.plusSeconds(60),
            T0.plusSeconds(60),
            null,
            T0.plusSeconds(60),
            com.melg.trading.core.backtesting.OrderStatus.ACTIVE,
            List.of("e1"),
            decision.plannedRisk());
    var exitFill =
        ledger.applyExitFill(
            target,
            new BigDecimal("1.03"),
            new BigDecimal("1.03"),
            T0.plusSeconds(120),
            T0.plusSeconds(60),
            T0.plusSeconds(120),
            "f2",
            "TARGET",
            "TARGET_EXIT",
            null,
            new BigDecimal("0.99"),
            new BigDecimal("1.03"));
    assertEquals(new BigDecimal("0.01"), exitFill.spreadCost());
    assertEquals(new BigDecimal("0.03"), ledger.trades().getFirst().spreadCost());
    assertEquals(new BigDecimal("0.00"), ledger.trades().getFirst().netPnl());
    assertEquals(new BigDecimal("10000.00"), ledger.cash());
  }

  @Test
  void subCentPlannedRiskRejectsInsteadOfConstructingInvalidAcceptedDecision() {
    var tiny =
        new InstrumentFacts(
            "TINY", "TINY", "TEST", new BigDecimal("0.0001"), new BigDecimal("0.01"), "USD");
    var config =
        new BacktestConfiguration(
            new BigDecimal("10000.00"),
            1,
            1,
            1,
            new BigDecimal("0.00"),
            0,
            0,
            BacktestConfiguration.TRADE_PRICE_PROXY,
            BacktestConfiguration.STOP_FIRST,
            BacktestConfiguration.STRICT_TRADE_THROUGH,
            BacktestConfiguration.MARK_OPEN_AND_FLAG,
            BacktestConfiguration.REJECT_OPPOSING,
            null);
    var ledger = new TradingLedger(config, tiny);
    var risk = new RiskManager(config, tiny);
    TradeIntent subCent =
        new TradeIntent(
            "tiny",
            "p",
            "TINY",
            Direction.LONG,
            "MARKET",
            new BigDecimal("1.0000"),
            new BigDecimal("0.9999"),
            new BigDecimal("1.0010"),
            1,
            T0,
            T0.plusSeconds(3600),
            "setup:tiny",
            List.of("e1"));
    RiskDecision rejected = risk.validate(subCent, "p", T0, ledger, new BigDecimal("1.0000"));
    assertEquals(RiskDecision.RiskStatus.REJECTED, rejected.status());
    assertEquals("PLANNED_RISK_TOO_SMALL", rejected.reason());
    assertEquals(0, rejected.approvedQuantity());
    assertEquals(new BigDecimal("0.00"), rejected.plannedRisk());
    assertFalse(ledger.isExposed("TINY"));
    assertEquals(new BigDecimal("0.00"), ledger.reservedRiskTotal());

    TradeIntent halfCent =
        new TradeIntent(
            "boundary",
            "p",
            "TINY",
            Direction.LONG,
            "MARKET",
            new BigDecimal("1.0000"),
            new BigDecimal("0.5000"),
            new BigDecimal("1.1000"),
            1,
            T0,
            T0.plusSeconds(3600),
            "setup:boundary",
            List.of("e1"));
    RiskDecision accepted = risk.validate(halfCent, "p", T0, ledger, new BigDecimal("1.0000"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, accepted.status());
    assertEquals(new BigDecimal("0.01"), accepted.plannedRisk());
  }

  private static WorkingOrder order(RiskDecision decision, String id) {
    return new WorkingOrder(
        RiskManager.entryOrderId(id),
        id,
        decision.decisionId(),
        "p",
        BacktestingFixtures.CONTRACT,
        Direction.LONG,
        com.melg.trading.core.backtesting.OrderRole.ENTRY,
        com.melg.trading.core.backtesting.OrderType.STOP,
        1,
        new BigDecimal("21500.00"),
        new BigDecimal("21498.00"),
        new BigDecimal("21504.00"),
        null,
        T0,
        T0,
        T0.plusSeconds(3600),
        null,
        com.melg.trading.core.backtesting.OrderStatus.PENDING,
        List.of("e1"),
        decision.plannedRisk());
  }

  private static void assertReason(RiskManager risk, TradingLedger ledger, TradeIntent intent) {
    var decision = risk.validate(intent, "p", T0, ledger, new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, decision.status(), decision.reason());
  }
}
