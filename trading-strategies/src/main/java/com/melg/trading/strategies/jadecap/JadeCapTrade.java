package com.melg.trading.strategies.jadecap;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** One admitted JadeCap setup, tracked until the simulator reports its terminal outcome. */
final class JadeCapTrade {
  private final TradeIntent intent;
  private final JadeCapEntry prices;
  private final JadeCapSchedule.Window window;
  private StrategyState state = StrategyState.IDLE;

  JadeCapTrade(TradeIntent intent, JadeCapEntry prices, JadeCapSchedule.Window window) {
    this.intent = intent;
    this.prices = prices;
    this.window = window;
  }

  boolean done() {
    return state == StrategyState.DONE;
  }

  StrategyState state() {
    return state;
  }

  StrategyDecision arm(Instant watermark, String lookback) {
    return transition(watermark, StrategyState.ENTRY_ARMED, "ENTRY_ARMED", "lookback=" + lookback);
  }

  Optional<TargetModification> feedback(
      ExecutionReport report,
      Instant watermark,
      Instant availableAt,
      List<StrategyDecision> decisions) {
    if (done()
        || !intent.intentId().equals(report.intentId())
        || !intent.contractId().equals(report.contractId())
        || report.reportedAt().isAfter(availableAt)) {
      return Optional.empty();
    }
    boolean pending = state == StrategyState.ENTRY_ARMED || state == StrategyState.CANCEL_PENDING;
    switch (report.type()) {
      case FULL_FILL -> {
        if (pending) {
          decisions.add(
              transition(watermark, StrategyState.IN_TRADE, "ENTRY_FILLED", report.reason()));
          if (prices.validAt(report.price())) {
            return Optional.of(
                new TargetModification(
                    intent.intentId() + ":3R",
                    intent.profileId(),
                    intent.intentId(),
                    intent.contractId(),
                    prices.targetFrom(report.price()),
                    availableAt,
                    "ACTUAL_FILL_GROSS_3R"));
          }
          throw new IllegalStateException(
              "JadeCap limit filled with invalid directional risk: " + report.price());
        }
      }
      case REJECTED, CANCEL_ACKNOWLEDGED -> {
        if (pending) {
          decisions.add(
              transition(watermark, StrategyState.DONE, report.type().name(), report.reason()));
        }
      }
      case FLAT_CONFIRMED -> {
        if (!pending) {
          decisions.add(
              transition(watermark, StrategyState.DONE, "FLAT_CONFIRMED", report.reason()));
        }
      }
    }
    return Optional.empty();
  }

  Optional<ProtectiveRequest> manage(
      Instant watermark,
      Instant availableAt,
      Optional<CandleBar> base,
      List<StrategyDecision> decisions) {
    boolean touched =
        base.filter(bar -> bar.start().compareTo(intent.availableAt()) >= 0)
            .filter(prices::touchesParent)
            .isPresent();
    if (state == StrategyState.ENTRY_ARMED) {
      if (touched || !watermark.isBefore(window.expiresAt())) {
        return Optional.of(
            request(
                watermark,
                availableAt,
                ProtectiveAction.CANCEL_ENTRY,
                StrategyState.CANCEL_PENDING,
                touched ? "PARENT_EXTREME_TOUCHED" : "ENTRY_WINDOW_EXPIRED",
                decisions));
      }
    } else if (state == StrategyState.IN_TRADE) {
      String reason = exitReason(watermark, touched);
      if (reason != null) {
        return Optional.of(
            request(
                watermark,
                availableAt,
                ProtectiveAction.EXIT_POSITION,
                StrategyState.EXIT_PENDING,
                reason,
                decisions));
      }
    }
    return Optional.empty();
  }

  private String exitReason(Instant watermark, boolean touched) {
    if (!window.flattenAt().isAfter(window.holdingEnd())
        && !watermark.isBefore(window.flattenAt())) {
      return "SESSION_FLATTEN";
    }
    if (!watermark.isBefore(window.holdingEnd())) {
      return "TWO_H1_INTERVALS_ELAPSED";
    }
    return touched ? "PARENT_EXTREME_TOUCHED" : null;
  }

  private ProtectiveRequest request(
      Instant watermark,
      Instant availableAt,
      ProtectiveAction action,
      StrategyState next,
      String reason,
      List<StrategyDecision> decisions) {
    decisions.add(transition(watermark, next, action.name(), reason));
    return new ProtectiveRequest(
        intent.intentId() + ":" + action,
        intent.profileId(),
        intent.contractId(),
        action,
        intent.intentId(),
        availableAt,
        reason);
  }

  private StrategyDecision transition(
      Instant watermark, StrategyState next, String outcome, String reason) {
    var decision =
        new StrategyDecision(
            intent.intentId() + ":" + outcome,
            watermark,
            intent.profileId(),
            state,
            next,
            outcome,
            reason,
            intent.evidenceIds(),
            intent.setupId());
    state = next;
    return decision;
  }
}
