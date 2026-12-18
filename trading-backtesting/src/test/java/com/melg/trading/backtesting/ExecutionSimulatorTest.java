package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.bar;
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
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.backtesting.TradeRecord;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ExecutionSimulatorTest {
  @Test
  void pocHandCalculationMarketEntryStopExitCostsAndTrade() {
    Fixture f = new Fixture(config());
    TradeIntent intent = longMarket("poc", "20000.00", "19990.00", "20020.00");
    RiskDecision risk = f.accept(intent, "20000.00");
    f.sim.submitEntry(intent, risk, T0);
    var entry =
        f.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20005.00", "19999.00", "20000.00"),
            T0.plusSeconds(60));
    assertEquals(1, entry.size());
    assertEquals(ExecutionReportType.FULL_FILL, entry.getFirst().type());
    assertEquals(new BigDecimal("20000.25"), entry.getFirst().price());
    var exit =
        f.sim.processInterval(
            bar(T0.plusSeconds(120), "20000.00", "20005.00", "19989.00", "19995.00"),
            T0.plusSeconds(120));
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, exit.getFirst().type());
    assertEquals("STOP_EXIT", exit.getFirst().reason());
    TradeRecord trade = f.ledger.trades().getFirst();
    assertEquals(new BigDecimal("-21.00"), trade.grossPnl());
    assertEquals(new BigDecimal("0.80"), trade.fees());
    assertEquals(new BigDecimal("0.50"), trade.spreadCost());
    assertEquals(new BigDecimal("1.00"), trade.slippageCost());
    assertEquals(new BigDecimal("-22.30"), trade.netPnl());
    assertEquals(new BigDecimal("22.30"), trade.plannedRisk());
    assertEquals(new BigDecimal("9977.70"), f.ledger.cash());
    assertEquals(OrderStatus.FILLED, f.sim.orderRecords().getFirst().status());
    assertEquals("STOP", f.ledger.fills().get(1).reason());
  }

  @Test
  void stopEntryTriggerGapAndTargetExit() {
    Fixture trigger = new Fixture(config());
    TradeIntent intent = longStop("trigger");
    RiskDecision risk = trigger.accept(intent, "21499.00");
    trigger.sim.submitEntry(intent, risk, T0);
    var entry =
        trigger.sim.processInterval(
            bar(T0.plusSeconds(60), "21499.00", "21500.00", "21499.00", "21500.00"),
            T0.plusSeconds(60));
    assertEquals(ExecutionReportType.FULL_FILL, entry.getFirst().type());
    assertEquals(new BigDecimal("21500.25"), entry.getFirst().price());
    var touchTarget =
        trigger.sim.processInterval(
            bar(T0.plusSeconds(120), "21500.00", "21504.00", "21499.00", "21503.00"),
            T0.plusSeconds(120));
    assertTrue(touchTarget.isEmpty());
    var target =
        trigger.sim.processInterval(
            bar(T0.plusSeconds(180), "21503.00", "21504.50", "21502.00", "21504.00"),
            T0.plusSeconds(180));
    assertEquals("TARGET_EXIT", target.getFirst().reason());
    assertEquals(new BigDecimal("21504.00"), target.getFirst().price());
    assertEquals(new BigDecimal("6.20"), trigger.ledger.trades().getFirst().netPnl());

    Fixture gap = new Fixture(config());
    TradeIntent gapIntent =
        intent(
            "gap",
            Direction.LONG,
            "RESTING_STOP",
            "21500.25",
            "21498.00",
            "21504.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision gapRisk = gap.accept(gapIntent, "21499.00");
    gap.sim.submitEntry(gapIntent, gapRisk, T0);
    var gapFill =
        gap.sim.processInterval(
            bar(T0.plusSeconds(60), "21501.00", "21502.00", "21500.50", "21501.00"),
            T0.plusSeconds(60));
    assertEquals(new BigDecimal("21501.25"), gapFill.getFirst().price());
    assertEquals("STOP_GAP", gap.ledger.fills().getFirst().reason());
  }

  @Test
  void limitRequiresStrictTradeThroughAndNoSlippage() {
    Fixture f = new Fixture(config());
    TradeIntent limit =
        intent(
            "limit",
            Direction.LONG,
            "RESTING_LIMIT",
            "21500.00",
            "21498.00",
            "21504.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision risk = f.accept(limit, "21501.00");
    f.sim.submitEntry(limit, risk, T0);
    var touch =
        f.sim.processInterval(
            bar(T0.plusSeconds(60), "21501.00", "21502.00", "21500.00", "21501.00"),
            T0.plusSeconds(60));
    assertTrue(touch.isEmpty());
    var fill =
        f.sim.processInterval(
            bar(T0.plusSeconds(120), "21500.00", "21501.00", "21499.75", "21500.25"),
            T0.plusSeconds(120));
    assertEquals(new BigDecimal("21500.00"), fill.getFirst().price());
    assertEquals(BigDecimal.ZERO.setScale(2), f.ledger.fills().getFirst().slippageAmount());
    assertEquals(new BigDecimal("5.80"), risk.plannedRisk());
  }

  @Test
  void expiryBoundaryIntraBarPreIntervalAndAvailability() {
    Fixture f = new Fixture(config());
    TradeIntent atBoundary =
        intent(
            "boundary",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(60));
    RiskDecision risk = f.accept(atBoundary, "20000.00");
    f.sim.submitEntry(atBoundary, risk, T0);
    var fill =
        f.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(60));
    assertEquals(ExecutionReportType.FULL_FILL, fill.getFirst().type());

    Fixture intra = new Fixture(config());
    TradeIntent across =
        intent(
            "across",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(30));
    RiskDecision acrossRisk = intra.accept(across, "20000.00");
    intra.sim.submitEntry(across, acrossRisk, T0);
    var skipped =
        intra.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(60));
    assertEquals(ExecutionReportType.CANCEL_ACKNOWLEDGED, skipped.getFirst().type());
    assertEquals("INTRA_BAR_EXPIRY", skipped.getFirst().reason());
    assertTrue(intra.ledger.fills().isEmpty());
    assertEquals(BigDecimal.ZERO.setScale(2), intra.ledger.reservedRiskTotal());

    Fixture pre = new Fixture(config());
    TradeIntent preIntent =
        intent(
            "pre",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(60));
    RiskDecision preRisk = pre.accept(preIntent, "20000.00");
    pre.sim.submitEntry(preIntent, preRisk, T0);
    var expired =
        pre.sim.processInterval(
            bar(T0.plusSeconds(120), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(120));
    assertEquals("EXPIRED", expired.getFirst().reason());

    Fixture future = new Fixture(config());
    TradeIntent futureIntent =
        intent(
            "future",
            Direction.LONG,
            "MARKET",
            "20000.00",
            "19990.00",
            "20020.00",
            T0.plusSeconds(60),
            T0.plusSeconds(3600));
    RiskDecision futureRisk = future.acceptAt(futureIntent, "20000.00", T0.plusSeconds(60));
    future.sim.submitEntry(futureIntent, futureRisk, T0.plusSeconds(60));
    var unavailable =
        future.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(60));
    assertTrue(unavailable.isEmpty());
    var later =
        future.sim.processInterval(
            bar(T0.plusSeconds(120), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(120));
    assertEquals(ExecutionReportType.FULL_FILL, later.getFirst().type());
  }

  @Test
  void sameIntervalProtectionAmbiguityTargetActivationAndGapStop() {
    Fixture same = new Fixture(config());
    TradeIntent entry = longMarket("same", "20000.00", "19990.00", "20020.00");
    RiskDecision sameRisk = same.accept(entry, "20000.00");
    same.sim.submitEntry(entry, sameRisk, T0);
    var reports =
        same.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20001.00", "19989.00", "19995.00"),
            T0.plusSeconds(60));
    assertEquals(2, reports.size());
    assertEquals(ExecutionReportType.FULL_FILL, reports.get(0).type());
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, reports.get(1).type());
    assertEquals("STOP_EXIT", reports.get(1).reason());
    assertEquals("SAME_INTERVAL_PROTECTION", same.ledger.trades().getFirst().ambiguityMarker());
    assertEquals(OrderStatus.CANCELLED_ON_FLAT, same.sim.orderRecords().get(2).status());

    Fixture ambiguous = new Fixture(config());
    TradeIntent ambEntry = longMarket("amb", "20000.00", "19990.00", "20010.00");
    RiskDecision ambRisk = ambiguous.accept(ambEntry, "20000.00");
    ambiguous.sim.submitEntry(ambEntry, ambRisk, T0);
    ambiguous.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    var ambExit =
        ambiguous.sim.processInterval(
            bar(T0.plusSeconds(120), "20000.00", "20011.00", "19989.00", "20000.00"),
            T0.plusSeconds(120));
    assertEquals("STOP_EXIT", ambExit.getFirst().reason());
    assertEquals("STOP_FIRST_AMBIGUOUS", ambiguous.ledger.trades().getFirst().ambiguityMarker());
    assertEquals(1, ambiguous.ledger.trades().size());

    Fixture delayedTarget = new Fixture(config());
    TradeIntent targetEntry = longMarket("target", "20000.00", "19990.00", "20010.00");
    RiskDecision targetRisk = delayedTarget.accept(targetEntry, "20000.00");
    delayedTarget.sim.submitEntry(targetEntry, targetRisk, T0);
    var onlyEntry =
        delayedTarget.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20011.00", "19999.00", "20010.00"),
            T0.plusSeconds(60));
    assertEquals(1, onlyEntry.size());
    assertEquals(ExecutionReportType.FULL_FILL, onlyEntry.getFirst().type());
    var targetExit =
        delayedTarget.sim.processInterval(
            bar(T0.plusSeconds(120), "20005.00", "20010.25", "20001.00", "20010.00"),
            T0.plusSeconds(120));
    assertEquals("TARGET_EXIT", targetExit.getFirst().reason());
    assertEquals(new BigDecimal("20010.00"), targetExit.getFirst().price());

    Fixture gapStop = new Fixture(config());
    TradeIntent gapEntry = longMarket("gapstop", "20000.00", "19990.00", "20020.00");
    RiskDecision gapRisk = gapStop.accept(gapEntry, "20000.00");
    gapStop.sim.submitEntry(gapEntry, gapRisk, T0);
    gapStop.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    var gapExit =
        gapStop.sim.processInterval(
            bar(T0.plusSeconds(120), "19985.00", "19990.00", "19984.00", "19988.00"),
            T0.plusSeconds(120));
    assertEquals("STOP_EXIT", gapExit.getFirst().reason());
    assertEquals(new BigDecimal("19984.75"), gapExit.getFirst().price());
    assertEquals("STOP_GAP", gapStop.ledger.fills().get(1).reason());
    assertEquals(new BigDecimal("-32.30"), gapStop.ledger.trades().getFirst().netPnl());
  }

  @Test
  void targetModificationAppliesAndValidates() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longMarket("mod", "21500.00", "21498.00", "21504.00");
    RiskDecision risk = f.accept(entry, "21499.00");
    f.sim.submitEntry(entry, risk, T0);
    f.sim.processInterval(
        bar(T0.plusSeconds(60), "21499.00", "21500.50", "21499.00", "21499.25"),
        T0.plusSeconds(60));
    var modification =
        new TargetModification(
            "target:mod",
            BacktestingFixtures.PROFILE,
            "mod",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21504.75"),
            T0.plusSeconds(60),
            "actual-fill 2R target");
    f.sim.applyTargetModification(modification, T0.plusSeconds(60));
    var noExit =
        f.sim.processInterval(
            bar(T0.plusSeconds(120), "21500.00", "21504.50", "21499.00", "21504.00"),
            T0.plusSeconds(120));
    assertTrue(noExit.isEmpty());
    var exit =
        f.sim.processInterval(
            bar(T0.plusSeconds(180), "21504.00", "21505.00", "21503.00", "21504.50"),
            T0.plusSeconds(180));
    assertEquals("TARGET_EXIT", exit.getFirst().reason());
    assertEquals(new BigDecimal("21504.75"), exit.getFirst().price());

    Fixture invalid = new Fixture(config());
    TradeIntent invalidEntry = longMarket("invalid", "21500.00", "21498.00", "21504.00");
    RiskDecision invalidRisk = invalid.accept(invalidEntry, "21499.00");
    invalid.sim.submitEntry(invalidEntry, invalidRisk, T0);
    invalid.sim.processInterval(
        bar(T0.plusSeconds(60), "21499.00", "21500.00", "21499.00", "21499.00"),
        T0.plusSeconds(60));
    invalid.sim.applyTargetModification(
        new TargetModification(
            "bad",
            BacktestingFixtures.PROFILE,
            "invalid",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21500.10"),
            T0.plusSeconds(60),
            "bad"),
        T0.plusSeconds(60));
    invalid.sim.applyTargetModification(
        new TargetModification(
            "future",
            BacktestingFixtures.PROFILE,
            "invalid",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21505.00"),
            T0.plusSeconds(120),
            "future"),
        T0.plusSeconds(60));
    invalid.sim.applyTargetModification(
        new TargetModification(
            "missing",
            BacktestingFixtures.PROFILE,
            "other",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21505.00"),
            T0.plusSeconds(60),
            "missing"),
        T0.plusSeconds(60));
    assertEquals(new BigDecimal("21504.00"), invalid.ledger.openPosition().targetPrice());
    assertTrue(
        invalid.journal.events().stream()
            .anyMatch(e -> e.type().equals("TARGET_MODIFICATION_REJECTED")));
  }

  @Test
  void cancelExitRacesAndEndOfData() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longStop("cancel");
    RiskDecision risk = f.accept(entry, "21499.00");
    f.sim.submitEntry(entry, risk, T0);
    var cancel =
        new ProtectiveRequest(
            "cancel:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.CANCEL_ENTRY,
            "cancel",
            T0,
            "entry expired");
    var ack = f.sim.cancelEntry(cancel, T0);
    assertEquals(ExecutionReportType.CANCEL_ACKNOWLEDGED, ack.getFirst().type());
    assertEquals("CANCELLED", ack.getFirst().reason());
    var noFill =
        f.sim.processInterval(
            bar(T0.plusSeconds(60), "21499.00", "21501.00", "21499.00", "21500.00"),
            T0.plusSeconds(60));
    assertTrue(noFill.isEmpty());
    assertEquals(BigDecimal.ZERO.setScale(2), f.ledger.reservedRiskTotal());
    var duplicate = f.sim.cancelEntry(cancel, T0.plusSeconds(60));
    assertEquals("ALREADY_TERMINAL", duplicate.getFirst().reason());

    Fixture exitFixture = new Fixture(config());
    TradeIntent exitEntry = longMarket("exit", "20000.00", "19990.00", "20020.00");
    RiskDecision exitRisk = exitFixture.accept(exitEntry, "20000.00");
    exitFixture.sim.submitEntry(exitEntry, exitRisk, T0);
    exitFixture.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    exitFixture.sim.requestExit(
        new ProtectiveRequest(
            "exit:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "exit",
            T0.plusSeconds(60),
            "flatten deadline"),
        T0.plusSeconds(60));
    var flat =
        exitFixture.sim.processInterval(
            bar(T0.plusSeconds(120), "20002.00", "20003.00", "20001.00", "20002.00"),
            T0.plusSeconds(120));
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, flat.getFirst().type());
    assertEquals("STRATEGY_FLATTEN", flat.getFirst().reason());
    assertEquals(new BigDecimal("20001.75"), flat.getFirst().price());

    Fixture open = new Fixture(config());
    TradeIntent openEntry = longMarket("open", "20000.00", "19990.00", "20020.00");
    RiskDecision openRisk = open.accept(openEntry, "20000.00");
    open.sim.submitEntry(openEntry, openRisk, T0);
    open.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    open.ledger.mark(T0.plusSeconds(60), new BigDecimal("20000.00"));
    open.sim.finish(T0.plusSeconds(60));
    assertTrue(open.ledger.hasOpenPosition());
    assertTrue(
        open.sim.orderRecords().stream()
            .noneMatch(o -> o.role() == com.melg.trading.core.backtesting.OrderRole.EXIT));
    assertEquals(
        1, open.sim.orderRecords().stream().filter(o -> o.status() == OrderStatus.ACTIVE).count());
    assertEquals(new BigDecimal("20000.00"), open.ledger.openPosition().markPrice());

    Fixture pending = new Fixture(config());
    TradeIntent pendingEntry = longStop("pending");
    RiskDecision pendingRisk = pending.accept(pendingEntry, "21499.00");
    pending.sim.submitEntry(pendingEntry, pendingRisk, T0);
    pending.sim.finish(T0);
    assertEquals(OrderStatus.CANCELLED_END_OF_DATA, pending.sim.orderRecords().getFirst().status());
    assertEquals(BigDecimal.ZERO.setScale(2), pending.ledger.reservedRiskTotal());
  }

  @Test
  void shortDirectionAndManagementExitReasonTokens() {
    Fixture f = new Fixture(config());
    TradeIntent shortIntent =
        intent(
            "short",
            Direction.SHORT,
            "MARKET",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision risk = f.accept(shortIntent, "20000.00");
    f.sim.submitEntry(shortIntent, risk, T0);
    var fill =
        f.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(60));
    assertEquals(new BigDecimal("19999.75"), fill.getFirst().price());
    f.sim.requestExit(
        new ProtectiveRequest(
            "exit:room",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "short",
            T0.plusSeconds(60),
            "actual-fill room failed"),
        T0.plusSeconds(60));
    var exit =
        f.sim.processInterval(
            bar(T0.plusSeconds(120), "19995.00", "19996.00", "19994.00", "19995.00"),
            T0.plusSeconds(120));
    assertEquals("MANAGEMENT_EXIT", exit.getFirst().reason());
    assertEquals(new BigDecimal("19995.25"), exit.getFirst().price());
    assertTrue(f.ledger.trades().getFirst().netPnl().signum() > 0);
  }

  @Test
  void delayedPublicationPreventsRetroactiveEntryAndExitFills() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longMarket("delayed", "20000.00", "19990.00", "20020.00");
    Instant published = T0.plusSeconds(180);
    RiskDecision risk =
        f.risk.validate(
            entry, BacktestingFixtures.PROFILE, published, f.ledger, new BigDecimal("20000.00"));
    assertEquals(RiskDecision.RiskStatus.ACCEPTED, risk.status());
    f.sim.submitEntry(entry, risk, published);
    assertTrue(
        f.sim
            .processInterval(
                bar(T0.plusSeconds(60), "20000.00", "20005.00", "19999.00", "20000.00"),
                T0.plusSeconds(60))
            .isEmpty());
    assertTrue(
        f.sim
            .processInterval(
                bar(T0.plusSeconds(120), "20000.00", "20005.00", "19999.00", "20000.00"),
                T0.plusSeconds(120))
            .isEmpty());
    assertTrue(
        f.sim
            .processInterval(
                bar(T0.plusSeconds(180), "20000.00", "20005.00", "19999.00", "20000.00"),
                T0.plusSeconds(180))
            .isEmpty());
    var fill =
        f.sim.processInterval(
            bar(T0.plusSeconds(240), "20000.00", "20001.00", "19999.00", "20000.00"),
            T0.plusSeconds(240));
    assertEquals(ExecutionReportType.FULL_FILL, fill.getFirst().type());
    assertEquals(published, f.sim.orderRecords().getFirst().submittedAt());
    assertEquals(published, f.sim.orderRecords().getFirst().availableAt());
    assertEquals(T0.plusSeconds(240), f.ledger.fills().getFirst().intervalEnd());

    Instant exitDecision = T0.plusSeconds(300);
    f.sim.requestExit(
        new ProtectiveRequest(
            "exit:delayed",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "delayed",
            T0.plusSeconds(240),
            "delayed exit"),
        exitDecision);
    assertTrue(
        f.sim
            .processInterval(
                bar(T0.plusSeconds(300), "20000.00", "20001.00", "19999.00", "20000.00"),
                T0.plusSeconds(300))
            .isEmpty());
    var flat =
        f.sim.processInterval(
            bar(T0.plusSeconds(360), "20002.00", "20003.00", "20001.00", "20002.00"),
            T0.plusSeconds(360));
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, flat.getFirst().type());
    assertEquals(new BigDecimal("20001.75"), flat.getFirst().price());
    assertEquals(exitDecision, f.sim.orderRecords().getLast().availableAt());
  }

  @Test
  void cancellationOwnershipAndTerminalAcknowledgementAreStrictAndIdempotent() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longStop("owned");
    RiskDecision risk = f.accept(entry, "21499.00");
    f.sim.submitEntry(entry, risk, T0);
    var wrongProfile =
        new ProtectiveRequest(
            "cancel:other-profile",
            "OTHER_PROFILE",
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.CANCEL_ENTRY,
            "owned",
            T0,
            "wrong profile");
    assertTrue(f.sim.cancelEntry(wrongProfile, T0).isEmpty());
    var wrongContract =
        new ProtectiveRequest(
            "cancel:other-contract",
            BacktestingFixtures.PROFILE,
            "OTHER",
            ProtectiveAction.CANCEL_ENTRY,
            "owned",
            T0,
            "wrong contract");
    assertTrue(f.sim.cancelEntry(wrongContract, T0).isEmpty());
    assertEquals(OrderStatus.PENDING, f.sim.orderRecords().getFirst().status());
    assertTrue(f.ledger.isExposed(BacktestingFixtures.CONTRACT));
    assertTrue(
        f.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("CANCEL_REQUEST_IGNORED") && e.detail().equals("OWNER_MISMATCH")));

    var cancel =
        new ProtectiveRequest(
            "cancel:owned",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.CANCEL_ENTRY,
            "owned",
            T0,
            "valid cancel");
    var ack = f.sim.cancelEntry(cancel, T0);
    assertEquals("CANCELLED", ack.getFirst().reason());
    var terminal = f.sim.cancelEntry(cancel, T0.plusSeconds(60));
    assertEquals("ALREADY_TERMINAL", terminal.getFirst().reason());
    int journalSize = f.journal.events().size();
    assertTrue(f.sim.cancelEntry(cancel, T0.plusSeconds(120)).isEmpty());
    assertTrue(f.sim.cancelEntry(cancel, T0.plusSeconds(180)).isEmpty());
    assertEquals(journalSize, f.journal.events().size());
    assertEquals(BigDecimal.ZERO.setScale(2), f.ledger.reservedRiskTotal());

    Fixture g = new Fixture(config());
    TradeIntent exitEntry = longMarket("exit-owned", "20000.00", "19990.00", "20020.00");
    RiskDecision exitRisk = g.accept(exitEntry, "20000.00");
    g.sim.submitEntry(exitEntry, exitRisk, T0);
    g.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    g.sim.requestExit(
        new ProtectiveRequest(
            "exit:wrong-profile",
            "OTHER_PROFILE",
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "exit-owned",
            T0.plusSeconds(60),
            "wrong profile"),
        T0.plusSeconds(60));
    g.sim.requestExit(
        new ProtectiveRequest(
            "exit:wrong-contract",
            BacktestingFixtures.PROFILE,
            "OTHER",
            ProtectiveAction.EXIT_POSITION,
            "exit-owned",
            T0.plusSeconds(60),
            "wrong contract"),
        T0.plusSeconds(60));
    assertTrue(g.sim.orderRecords().stream().noneMatch(o -> o.role().name().equals("EXIT")));
    g.sim.requestExit(
        new ProtectiveRequest(
            "exit:valid",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "exit-owned",
            T0.plusSeconds(60),
            "valid exit"),
        T0.plusSeconds(60));
    var flat =
        g.sim.processInterval(
            bar(T0.plusSeconds(120), "20002.00", "20003.00", "20001.00", "20002.00"),
            T0.plusSeconds(120));
    assertEquals(ExecutionReportType.FLAT_CONFIRMED, flat.getFirst().type());
  }

  @Test
  void shortRestingStopAndLimitCoverTouchGapAndStrictTradeThrough() {
    Fixture touch = new Fixture(config());
    TradeIntent stopTouch =
        intent(
            "short-stop-touch",
            Direction.SHORT,
            "RESTING_STOP",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision touchRisk = touch.accept(stopTouch, "20002.00");
    touch.sim.submitEntry(stopTouch, touchRisk, T0);
    var touchFill =
        touch.sim.processInterval(
            bar(T0.plusSeconds(60), "20002.00", "20005.00", "20000.00", "20001.00"),
            T0.plusSeconds(60));
    assertEquals(ExecutionReportType.FULL_FILL, touchFill.getFirst().type());
    assertEquals(new BigDecimal("19999.75"), touchFill.getFirst().price());
    assertEquals("STOP", touch.ledger.fills().getFirst().reason());

    Fixture gap = new Fixture(config());
    TradeIntent stopGap =
        intent(
            "short-stop-gap",
            Direction.SHORT,
            "RESTING_STOP",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision gapRisk = gap.accept(stopGap, "20002.00");
    gap.sim.submitEntry(stopGap, gapRisk, T0);
    var gapFill =
        gap.sim.processInterval(
            bar(T0.plusSeconds(60), "19998.00", "20001.00", "19997.00", "19999.00"),
            T0.plusSeconds(60));
    assertEquals(new BigDecimal("19997.75"), gapFill.getFirst().price());
    assertEquals("STOP_GAP", gap.ledger.fills().getFirst().reason());

    Fixture limit = new Fixture(config());
    TradeIntent shortLimit =
        intent(
            "short-limit",
            Direction.SHORT,
            "RESTING_LIMIT",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision limitRisk = limit.accept(shortLimit, "19999.00");
    limit.sim.submitEntry(shortLimit, limitRisk, T0);
    assertTrue(
        limit
            .sim
            .processInterval(
                bar(T0.plusSeconds(60), "19999.00", "20000.00", "19998.00", "19999.00"),
                T0.plusSeconds(60))
            .isEmpty());
    var limitFill =
        limit.sim.processInterval(
            bar(T0.plusSeconds(120), "19999.00", "20000.25", "19999.00", "20000.25"),
            T0.plusSeconds(120));
    assertEquals(ExecutionReportType.FULL_FILL, limitFill.getFirst().type());
    assertEquals(new BigDecimal("20000.00"), limitFill.getFirst().price());
    assertEquals(BigDecimal.ZERO.setScale(2), limit.ledger.fills().getFirst().slippageAmount());
    assertEquals("LIMIT", limit.ledger.fills().getFirst().reason());
  }

  @Test
  void simulatorGuardsAndRequestPreconditions() {
    Fixture mismatch = new Fixture(config());
    assertThrows(
        IllegalStateException.class,
        () ->
            mismatch.sim.processInterval(bar(T0.plusSeconds(60), "20000.00"), T0.plusSeconds(120)));

    Fixture empty = new Fixture(config());
    assertTrue(
        empty
            .sim
            .cancelEntry(
                new ProtectiveRequest(
                    "cancel:missing",
                    BacktestingFixtures.PROFILE,
                    BacktestingFixtures.CONTRACT,
                    ProtectiveAction.CANCEL_ENTRY,
                    "missing",
                    T0,
                    "none"),
                T0)
            .isEmpty());
    assertTrue(
        empty.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("CANCEL_REQUEST_IGNORED")
                    && e.detail().equals("TARGET_NOT_FOUND")));
    empty.sim.requestExit(
        new ProtectiveRequest(
            "exit:none",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "position",
            T0,
            "none"),
        T0);
    assertTrue(
        empty.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("EXIT_REQUEST_IGNORED") && e.detail().equals("no open position")));
    empty.sim.applyTargetModification(
        new TargetModification(
            "target:none",
            BacktestingFixtures.PROFILE,
            "none",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("20001.00"),
            T0,
            "none"),
        T0);
    assertTrue(
        empty.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("TARGET_MODIFICATION_REJECTED")
                    && e.detail().equals("NO_OPEN_POSITION")));

    TradeIntent unsupported =
        intent(
            "unsupported",
            Direction.LONG,
            "BOGUS",
            "20000.00",
            "19990.00",
            "20020.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision rejected = empty.accept(unsupported, "20000.00");
    assertThrows(
        IllegalArgumentException.class, () -> empty.sim.submitEntry(unsupported, rejected, T0));
  }

  @Test
  void requestExitAliasDuplicateAndTargetMismatch() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longMarket("exit-alias", "20000.00", "19990.00", "20020.00");
    RiskDecision risk = f.accept(entry, "20000.00");
    f.sim.submitEntry(entry, risk, T0);
    f.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    f.sim.requestExit(
        new ProtectiveRequest(
            "exit:wrong",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "wrong-intent",
            T0.plusSeconds(60),
            "wrong"),
        T0.plusSeconds(60));
    assertTrue(
        f.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("EXIT_REQUEST_IGNORED")
                    && e.detail().equals("target does not match open position")));
    f.sim.requestExit(
        new ProtectiveRequest(
            "exit:alias",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "position",
            T0.plusSeconds(60),
            "alias"),
        T0.plusSeconds(60));
    assertEquals(1, f.sim.orderRecords().stream().filter(o -> o.role() == OrderRole.EXIT).count());
    f.sim.requestExit(
        new ProtectiveRequest(
            "exit:alias-2",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            ProtectiveAction.EXIT_POSITION,
            "position",
            T0.plusSeconds(60),
            "alias again"),
        T0.plusSeconds(120));
    assertEquals(1, f.sim.orderRecords().stream().filter(o -> o.role() == OrderRole.EXIT).count());
  }

  @Test
  void shortPositionStopGapTargetAndSameIntervalProtection() {
    String shortSpec = "short-exit";
    TradeIntent shortEntry =
        intent(
            shortSpec,
            Direction.SHORT,
            "MARKET",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));

    Fixture stop = new Fixture(config());
    RiskDecision stopRisk = stop.accept(shortEntry, "20000.00");
    stop.sim.submitEntry(shortEntry, stopRisk, T0);
    stop.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    var stopExit =
        stop.sim.processInterval(
            bar(T0.plusSeconds(120), "20000.00", "20012.00", "19999.00", "20005.00"),
            T0.plusSeconds(120));
    assertEquals("STOP_EXIT", stopExit.getFirst().reason());
    assertEquals(new BigDecimal("20010.25"), stopExit.getFirst().price());
    assertEquals("STOP", stop.ledger.fills().get(1).reason());

    Fixture gap = new Fixture(config());
    RiskDecision gapRisk = gap.accept(shortEntry, "20000.00");
    gap.sim.submitEntry(shortEntry, gapRisk, T0);
    gap.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    var gapExit =
        gap.sim.processInterval(
            bar(T0.plusSeconds(120), "20015.00", "20020.00", "20014.00", "20018.00"),
            T0.plusSeconds(120));
    assertEquals("STOP_EXIT", gapExit.getFirst().reason());
    assertEquals(new BigDecimal("20015.25"), gapExit.getFirst().price());
    assertEquals("STOP_GAP", gap.ledger.fills().get(1).reason());

    Fixture target = new Fixture(config());
    RiskDecision targetRisk = target.accept(shortEntry, "20000.00");
    target.sim.submitEntry(shortEntry, targetRisk, T0);
    target.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    var targetExit =
        target.sim.processInterval(
            bar(T0.plusSeconds(120), "20002.00", "20003.00", "19979.00", "19985.00"),
            T0.plusSeconds(120));
    assertEquals("TARGET_EXIT", targetExit.getFirst().reason());
    assertEquals(new BigDecimal("19980.00"), targetExit.getFirst().price());

    Fixture same = new Fixture(config());
    RiskDecision sameRisk = same.accept(shortEntry, "20000.00");
    same.sim.submitEntry(shortEntry, sameRisk, T0);
    var sameReports =
        same.sim.processInterval(
            bar(T0.plusSeconds(60), "20000.00", "20012.00", "19999.00", "20005.00"),
            T0.plusSeconds(60));
    assertEquals(2, sameReports.size());
    assertEquals("SAME_INTERVAL_PROTECTION", same.ledger.trades().getFirst().ambiguityMarker());
    assertFalse(same.ledger.hasOpenPosition());

    Fixture pendingStop = new Fixture(config());
    TradeIntent stopIntent = longStop("not-triggered");
    RiskDecision stopIntentRisk = pendingStop.accept(stopIntent, "21499.00");
    pendingStop.sim.submitEntry(stopIntent, stopIntentRisk, T0);
    assertTrue(
        pendingStop
            .sim
            .processInterval(
                bar(T0.plusSeconds(60), "21499.00", "21499.50", "21499.00", "21499.00"),
                T0.plusSeconds(60))
            .isEmpty());
  }

  @Test
  void targetModificationDelayedActivationAndGuardRejections() {
    Fixture f = new Fixture(config());
    TradeIntent entry = longMarket("mod-delayed", "21500.00", "21498.00", "21504.00");
    RiskDecision risk = f.accept(entry, "21499.00");
    f.sim.submitEntry(entry, risk, T0);
    f.sim.processInterval(
        bar(T0.plusSeconds(60), "21499.00", "21500.50", "21499.00", "21499.25"),
        T0.plusSeconds(60));
    Instant later = T0.plusSeconds(120);
    f.sim.applyTargetModification(
        new TargetModification(
            "target:later",
            BacktestingFixtures.PROFILE,
            "mod-delayed",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21504.75"),
            T0.plusSeconds(60),
            "later"),
        later);
    var targetOrder =
        f.sim.workingOrders().stream()
            .filter(o -> o.role == OrderRole.PROTECTIVE_TARGET)
            .findFirst()
            .orElseThrow();
    assertEquals(later, targetOrder.activeFrom);
    f.sim.applyTargetModification(
        new TargetModification(
            "wrong-contract",
            BacktestingFixtures.PROFILE,
            "mod-delayed",
            "OTHER",
            new BigDecimal("21504.75"),
            T0,
            "wrong contract"),
        later);
    f.sim.applyTargetModification(
        new TargetModification(
            "wrong-intent",
            BacktestingFixtures.PROFILE,
            "other-intent",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21504.75"),
            T0,
            "wrong intent"),
        later);
    f.sim.applyTargetModification(
        new TargetModification(
            "wrong-side",
            BacktestingFixtures.PROFILE,
            "mod-delayed",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("21499.00"),
            T0,
            "wrong side"),
        later);
    var details =
        f.journal.events().stream()
            .filter(e -> e.type().equals("TARGET_MODIFICATION_REJECTED"))
            .map(e -> e.detail())
            .toList();
    assertTrue(details.contains("TARGET_MISMATCH"));
    assertTrue(details.contains("TARGET_WRONG_SIDE"));

    Fixture shortFixture = new Fixture(config());
    TradeIntent shortEntry =
        intent(
            "short-target",
            Direction.SHORT,
            "MARKET",
            "20000.00",
            "20010.00",
            "19980.00",
            T0,
            T0.plusSeconds(3600));
    RiskDecision shortRisk = shortFixture.accept(shortEntry, "20000.00");
    shortFixture.sim.submitEntry(shortEntry, shortRisk, T0);
    shortFixture.sim.processInterval(
        bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
        T0.plusSeconds(60));
    shortFixture.sim.applyTargetModification(
        new TargetModification(
            "short-wrong-side",
            BacktestingFixtures.PROFILE,
            "short-target",
            BacktestingFixtures.CONTRACT,
            new BigDecimal("20000.25"),
            T0.plusSeconds(60),
            "wrong side"),
        T0.plusSeconds(60));
    assertTrue(
        shortFixture.journal.events().stream()
            .anyMatch(e ->
                e.type().equals("TARGET_MODIFICATION_REJECTED")
                    && e.detail().equals("TARGET_WRONG_SIDE")));
  }

  private static final class Fixture {
    final TradingLedger ledger;
    final RiskManager risk;
    final EventJournal journal = new EventJournal();
    final ExecutionSimulator sim;

    Fixture(BacktestConfiguration config) {
      ledger = new TradingLedger(config, instrument());
      risk = new RiskManager(config, instrument());
      sim = new ExecutionSimulator(config, instrument(), ledger, journal);
    }

    RiskDecision accept(TradeIntent intent, String markPrice) {
      return acceptAt(intent, markPrice, T0);
    }

    RiskDecision acceptAt(TradeIntent intent, String markPrice, java.time.Instant watermark) {
      return risk.validate(
          intent, BacktestingFixtures.PROFILE, watermark, ledger, new BigDecimal(markPrice));
    }
  }
}
