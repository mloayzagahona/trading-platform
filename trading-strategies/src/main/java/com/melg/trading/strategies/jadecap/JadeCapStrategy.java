package com.melg.trading.strategies.jadecap;

import static com.melg.trading.strategies.jadecap.JadeCapProfileConfig.PROFILE_ID;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Strategy for a standalone JadeCap run; consumes evidence and returns only neutral requests. */
final class JadeCapStrategy implements StrategyInstance {
  private final JadeCapProfileConfig config;
  private final JadeCapSchedule schedule;
  private final CapabilityId outsideCapability;
  private final CapabilityId locationCapability;
  private JadeCapTrade trade;
  private Instant lastSetupWatermark = Instant.MIN;

  JadeCapStrategy(
      JadeCapProfileConfig config,
      JadeCapSchedule schedule,
      CapabilityId outsideCapability,
      CapabilityId locationCapability) {
    this.config = config;
    this.schedule = schedule;
    this.outsideCapability = outsideCapability;
    this.locationCapability = locationCapability;
  }

  @Override
  public StrategyOutcome onSnapshot(StrategyInput input) {
    Instant watermark = input.snapshot().watermark();
    Instant now = input.snapshot().publishedAt();
    var decisions = new ArrayList<StrategyDecision>();
    var targets = new ArrayList<TargetModification>();
    var requests =
        trade == null
            ? List.<ProtectiveRequest>of()
            : manage(input, watermark, now, decisions, targets);

    boolean hasHourlyClose =
        input.snapshot().entries().stream()
            .map(BarClosed::bar)
            .anyMatch(bar ->
                bar.timeframe() == Timeframe.HOUR_1
                    && config.contractId().equals(bar.contractId()));
    if (!hasHourlyClose || !watermark.isAfter(lastSetupWatermark)) {
      return new StrategyOutcome(decisions, List.of(), requests, List.of(), targets);
    }
    lastSetupWatermark = watermark;
    var candidate =
        JadeCapSetup.observe(input, config.contractId(), outsideCapability, locationCapability);
    if (candidate.isEmpty()) {
      if (trade == null) {
        String id = "jadecap:" + config.contractId() + ":" + watermark;
        decisions.add(
            rejection(
                id + ":outside",
                id,
                watermark,
                StrategyState.IDLE,
                "OUTSIDE_CLOSURE_NOT_QUALIFIED",
                List.of()));
      }
      return new StrategyOutcome(decisions, List.of(), requests, List.of(), targets);
    }
    JadeCapSetup setup = candidate.orElseThrow();
    var admitted = admit(setup, watermark, now, decisions);
    return new StrategyOutcome(
        decisions, admitted.stream().toList(), requests, setup.observations(), targets);
  }

  private List<ProtectiveRequest> manage(
      StrategyInput input,
      Instant watermark,
      Instant now,
      List<StrategyDecision> decisions,
      List<TargetModification> targets) {
    JadeCapTrade active = trade;
    for (var report : input.executionReports()) {
      active.feedback(report, watermark, now, decisions).ifPresent(targets::add);
    }
    if (active.done()) {
      trade = null;
      targets.clear();
      return List.of();
    }
    var base =
        input.snapshot().entries().stream()
            .map(BarClosed::bar)
            .filter(bar -> bar.timeframe() == Timeframe.MINUTE_1 && !bar.truncated())
            .filter(bar -> config.contractId().equals(bar.contractId()))
            .findFirst();
    return active.manage(watermark, now, base, decisions).stream().toList();
  }

  private Optional<TradeIntent> admit(
      JadeCapSetup setup, Instant watermark, Instant now, List<StrategyDecision> decisions) {
    if (trade != null) {
      if (setup.location().isPresent()) {
        decisions.add(
            rejection(
                setup.id() + ":rejected",
                setup.id(),
                watermark,
                trade.state(),
                "ACTIVE_JADECAP_TRADE",
                setup.evidenceIds()));
      }
      return Optional.empty();
    }
    if (setup.location().isEmpty()) {
      return reject(setup, watermark, setup.locationRejection(), decisions);
    }
    var window = schedule.after(watermark).filter(next -> now.isBefore(next.expiresAt()));
    if (window.isEmpty()) {
      return reject(setup, watermark, "ENTRY_WINDOW_UNAVAILABLE", decisions);
    }
    var prices = setup.entry(config.tickSize());
    if (!prices.validAt(prices.limit())) {
      return reject(setup, watermark, "INVALID_ENTRY_GEOMETRY", decisions);
    }
    var eligible = window.orElseThrow();
    var intent = setup.intent(config, prices, now, eligible.expiresAt());
    trade = new JadeCapTrade(intent, prices, eligible);
    decisions.add(
        trade.arm(watermark, setup.location().orElseThrow().attributes().get("lookback")));
    return Optional.of(intent);
  }

  private static Optional<TradeIntent> reject(
      JadeCapSetup setup, Instant watermark, String reason, List<StrategyDecision> decisions) {
    decisions.add(
        rejection(
            setup.id() + ":rejected",
            setup.id(),
            watermark,
            StrategyState.IDLE,
            reason,
            setup.evidenceIds()));
    return Optional.empty();
  }

  private static StrategyDecision rejection(
      String id,
      String setupId,
      Instant watermark,
      StrategyState state,
      String reason,
      List<String> evidenceIds) {
    return new StrategyDecision(
        id, watermark, PROFILE_ID, state, state, "SETUP_REJECTED", reason, evidenceIds, setupId);
  }
}
