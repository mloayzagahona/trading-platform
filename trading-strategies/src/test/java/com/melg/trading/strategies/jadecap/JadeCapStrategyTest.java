package com.melg.trading.strategies.jadecap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JadeCapStrategyTest {
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final Instant OPEN = Instant.parse("2026-03-09T13:00:00Z");
  private static final CapabilityId OUTSIDE = new CapabilityId("fixture.outside");
  private static final CapabilityId LOCATION = new CapabilityId("fixture.location");

  @Test
  void providerUsesValidatedConfigurationAndFreshState() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new JadeCapProfileConfig(CONTRACT, decimal("0"), 1, 12));
    assertThrows(
        IllegalArgumentException.class,
        () -> new JadeCapProfileConfig(CONTRACT, decimal("0.25"), 0, 12));
    assertThrows(
        IllegalArgumentException.class,
        () -> new JadeCapProfileConfig(CONTRACT, decimal("0.25"), 1, 0));
    var provider = provider(at(300));
    assertEquals(StrategyApi.CURRENT, provider.descriptor().apiVersion());
    assertEquals(Set.of(OUTSIDE, LOCATION), provider.descriptor().requiredCapabilities());
    assertEquals(60, provider.descriptor().priority());
    var input = setup(Direction.LONG, true);
    var first = provider.createInstance();
    assertEquals(first.onSnapshot(input), provider.createInstance().onSnapshot(input));
    assertTrue(first.onSnapshot(input).intents().isEmpty());
  }

  @Test
  void roundsHalfTickLimitsAwayFromTheWrongSideAndUsesExclusiveNextHour() {
    var longOrder =
        provider(at(300))
            .createInstance()
            .onSnapshot(setup(Direction.LONG, true))
            .intents()
            .getFirst();
    var shortOrder =
        provider(at(300))
            .createInstance()
            .onSnapshot(setup(Direction.SHORT, true))
            .intents()
            .getFirst();
    assertEquals(decimal("100.00"), longOrder.entryPrice());
    assertEquals(decimal("96.75"), longOrder.stopPrice());
    assertEquals(decimal("109.75"), longOrder.targetPrice());
    assertEquals(decimal("100.25"), shortOrder.entryPrice());
    assertEquals(decimal("103.50"), shortOrder.stopPrice());
    assertEquals(decimal("90.50"), shortOrder.targetPrice());
    assertEquals(2, shortOrder.quantity());
    assertEquals(at(120), longOrder.availableAt());
    assertEquals(at(180), longOrder.expiresAt());
    var missing = provider(at(300)).createInstance().onSnapshot(setup(Direction.LONG, false));
    assertTrue(missing.intents().isEmpty());
    assertEquals("LOCATION_HISTORY_UNAVAILABLE", missing.decisions().getFirst().reason());
  }

  @Test
  void reconcilesFillBeforeInvalidationAndDoesNotOverrideSameMinuteStop() {
    var strategy = provider(at(300)).createInstance();
    var order = strategy.onSnapshot(setup(Direction.LONG, true)).intents().getFirst();
    var fill = report(order.intentId(), ExecutionReportType.FULL_FILL, "99.75", 121);
    var touch = observe(121, "97", "100", fill);
    var outcome = strategy.onSnapshot(touch);
    assertEquals(decimal("108.75"), outcome.targetModifications().getFirst().targetPrice());
    var exit = outcome.protectiveRequests().getFirst();
    assertEquals(ProtectiveAction.EXIT_POSITION, exit.action());
    assertEquals("PARENT_EXTREME_TOUCHED", exit.reason());
    assertEquals(at(121), exit.availableAt());
    assertEquals(order.intentId(), exit.targetIntentId());
    assertTrue(strategy.onSnapshot(touch).protectiveRequests().isEmpty());
    assertTrue(strategy.onSnapshot(touch).targetModifications().isEmpty());

    var stopped = provider(at(300)).createInstance();
    stopped.onSnapshot(setup(Direction.LONG, true));
    var flat = report(order.intentId(), ExecutionReportType.FLAT_CONFIRMED, null, 121);
    var stoppedOutcome = stopped.onSnapshot(observe(121, "96.50", "100", fill, flat));
    assertTrue(stoppedOutcome.protectiveRequests().isEmpty());
    assertTrue(stoppedOutcome.targetModifications().isEmpty());
    assertEquals(
        List.of("ENTRY_FILLED", "FLAT_CONFIRMED"),
        stoppedOutcome.decisions().stream().map(decision -> decision.outcome()).toList());
  }

  @Test
  void cancelsStillPendingEntryAndConsumesDefinitiveRejection() {
    var pending = provider(at(300)).createInstance();
    var order = pending.onSnapshot(setup(Direction.SHORT, true)).intents().getFirst();
    var cancel = pending.onSnapshot(observe(121, "100", "103.25")).protectiveRequests().getFirst();
    assertEquals(ProtectiveAction.CANCEL_ENTRY, cancel.action());
    assertEquals("PARENT_EXTREME_TOUCHED", cancel.reason());
    assertTrue(pending.onSnapshot(observe(122, "100", "103.50")).protectiveRequests().isEmpty());
    var ack = report(order.intentId(), ExecutionReportType.CANCEL_ACKNOWLEDGED, null, 123);
    assertEquals(1, pending.onSnapshot(observe(123, "100", "101", ack)).decisions().size());
    assertTrue(pending.onSnapshot(observe(124, "100", "101", ack)).decisions().isEmpty());

    var rejected = provider(at(300)).createInstance();
    rejected.onSnapshot(setup(Direction.SHORT, true));
    var refusal = report(order.intentId(), ExecutionReportType.REJECTED, null, 121);
    assertEquals(
        "REJECTED",
        rejected.onSnapshot(observe(121, "100", "101", refusal)).decisions().getFirst().outcome());
    assertTrue(rejected.onSnapshot(setup(Direction.SHORT, true)).intents().isEmpty());
  }

  @Test
  void recordsQualifiedSetupBlockedByAnOpenJadeCapTrade() {
    var strategy = provider(at(300)).createInstance();
    var order = strategy.onSnapshot(setup(Direction.LONG, true)).intents().getFirst();
    var fill = report(order.intentId(), ExecutionReportType.FULL_FILL, "100", 121);
    strategy.onSnapshot(observe(121, "99", "100", fill));

    var secondSetup = setup(Direction.LONG, true, 180);
    var blocked = strategy.onSnapshot(secondSetup);
    assertTrue(blocked.intents().isEmpty());
    assertTrue(blocked.protectiveRequests().isEmpty());
    assertEquals(1, blocked.decisions().size());
    var decision = blocked.decisions().getFirst();
    assertEquals(at(180), decision.watermark());
    assertEquals("SETUP_REJECTED", decision.outcome());
    assertEquals("ACTIVE_JADECAP_TRADE", decision.reason());
    assertEquals(StrategyState.IN_TRADE, decision.previousState());
    assertEquals(StrategyState.IN_TRADE, decision.nextState());
    assertEquals("setup:180", decision.generationId());
    assertEquals(List.of("outside:180", "location:180"), decision.evidenceIds());
    assertTrue(strategy.onSnapshot(secondSetup).decisions().isEmpty());
  }

  @Test
  void countsTheFillHourAndUsesLastM5OpportunityOnEarlyClose() {
    var timeout = provider(at(300)).createInstance();
    var order = timeout.onSnapshot(setup(Direction.SHORT, true)).intents().getFirst();
    var fill = report(order.intentId(), ExecutionReportType.FULL_FILL, "100.50", 180);
    assertEquals(
        decimal("91.50"),
        timeout
            .onSnapshot(observe(180, "100", "101", fill))
            .targetModifications()
            .getFirst()
            .targetPrice());
    assertTrue(timeout.onSnapshot(observe(239, "100", "101")).protectiveRequests().isEmpty());
    assertEquals(
        "TWO_H1_INTERVALS_ELAPSED",
        timeout.onSnapshot(observe(240, "100", "101")).protectiveRequests().getFirst().reason());

    var earlyClose = provider(at(173)).createInstance();
    var early = earlyClose.onSnapshot(setup(Direction.LONG, true)).intents().getFirst();
    assertEquals(at(170), early.expiresAt());
    var earlyFill = report(early.intentId(), ExecutionReportType.FULL_FILL, "100.00", 170);
    assertEquals(
        "SESSION_FLATTEN",
        earlyClose
            .onSnapshot(observe(170, "99", "101", earlyFill))
            .protectiveRequests()
            .getFirst()
            .reason());
    assertFalse(
        earlyClose.onSnapshot(observe(171, "99", "101")).protectiveRequests().stream()
            .anyMatch(request -> request.action() == ProtectiveAction.EXIT_POSITION));
    assertTrue(
        provider(at(120))
            .createInstance()
            .onSnapshot(setup(Direction.LONG, true))
            .intents()
            .isEmpty());
  }

  private static StrategyInput setup(Direction side, boolean location) {
    return setup(side, location, 120);
  }

  private static StrategyInput setup(Direction side, boolean location, int minute) {
    var bar = bar(Timeframe.HOUR_1, minute, 60, "97", "103.25");
    String setup = "setup:" + minute;
    var source = List.of(bar);
    var attributes =
        Map.of("eq", "100.125", "lookback", "12", "location", "LOCATION_HISTORY_UNAVAILABLE");
    var outside =
        new EvidenceResult(
            OUTSIDE,
            bar.end(),
            bar.end(),
            "outside:" + minute,
            "outside",
            side.name(),
            source,
            setup,
            setup,
            null,
            attributes);
    var locallyQualified =
        new EvidenceResult(
            LOCATION,
            bar.end(),
            bar.end(),
            "location:" + minute,
            "location",
            side.name(),
            source,
            setup,
            setup,
            null,
            attributes);
    return new StrategyInput(
        new MarketSnapshot(bar.end(), List.of(new BarClosed(bar))),
        List.of(),
        location ? List.of(outside, locallyQualified) : List.of(outside),
        List.of());
  }

  private static StrategyInput observe(
      int minute, String low, String high, ExecutionReport... reports) {
    var bar = bar(Timeframe.MINUTE_1, minute, 1, low, high);
    return new StrategyInput(
        new MarketSnapshot(bar.end(), List.of(new BarClosed(bar))),
        List.of(),
        List.of(),
        List.of(reports));
  }

  private static CandleBar bar(Timeframe frame, int end, int duration, String low, String high) {
    return new CandleBar(
        CONTRACT,
        frame,
        at(end - duration),
        at(end),
        at(end),
        end,
        decimal("100"),
        decimal(high),
        decimal(low),
        decimal("100"),
        1,
        false);
  }

  private static ExecutionReport report(
      String intent, ExecutionReportType type, String price, int minute) {
    return new ExecutionReport(
        "report:" + type,
        intent,
        CONTRACT,
        type,
        price == null ? null : decimal(price),
        price == null ? 0 : 2,
        type.name(),
        at(minute));
  }

  private static JadeCapStrategyProvider provider(Instant close) {
    var calendar = new FixtureCalendar(close);
    return new JadeCapStrategyProvider(
        new JadeCapProfileConfig(CONTRACT, decimal("0.25"), 2, 12),
        calendar,
        calendar,
        OUTSIDE,
        LOCATION);
  }

  private static Instant at(int minute) {
    return OPEN.plusSeconds(minute * 60L);
  }

  private static BigDecimal decimal(String value) {
    return new BigDecimal(value);
  }

  private record FixtureCalendar(Instant close)
      implements ExchangeCalendar, TradingSessionCalendar {
    @Override
    public String id() {
      return "SYNTHETIC";
    }

    @Override
    public String version() {
      return "1";
    }

    @Override
    public boolean isTradingMinute(Instant minute) {
      return !minute.isBefore(OPEN) && minute.isBefore(close);
    }

    @Override
    public ZoneId zone() {
      return ZoneId.of("America/New_York");
    }

    @Override
    public Optional<SessionWindow> sessionFor(Instant instant) {
      return isTradingMinute(instant)
          ? Optional.of(new SessionWindow(OPEN, close))
          : Optional.empty();
    }

    @Override
    public Optional<SessionWindow> nextSessionAfter(Instant instant) {
      return instant.isBefore(OPEN)
          ? Optional.of(new SessionWindow(OPEN, close))
          : Optional.empty();
    }
  }
}
