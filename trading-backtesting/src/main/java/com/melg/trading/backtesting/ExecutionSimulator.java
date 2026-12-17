package com.melg.trading.backtesting;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.OrderType;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** All-or-nothing OHLC execution simulator for entries, protection, requests, and expiry. */
final class ExecutionSimulator {
  private final BacktestConfiguration config;
  private final InstrumentFacts instrument;
  private final TradingLedger ledger;
  private final EventJournal journal;
  private final List<WorkingOrder> orders = new ArrayList<>();
  private final Set<String> alreadyTerminalAcknowledged = new HashSet<>();
  private long reportCounter;

  ExecutionSimulator(
      BacktestConfiguration config,
      InstrumentFacts instrument,
      TradingLedger ledger,
      EventJournal journal) {
    this.config = Objects.requireNonNull(config, "config");
    this.instrument = Objects.requireNonNull(instrument, "instrument");
    this.ledger = Objects.requireNonNull(ledger, "ledger");
    this.journal = Objects.requireNonNull(journal, "journal");
  }

  WorkingOrder submitEntry(TradeIntent intent, RiskDecision risk, Instant decisionTime) {
    Instant availableAt =
        intent.availableAt().isAfter(decisionTime) ? intent.availableAt() : decisionTime;
    WorkingOrder order =
        new WorkingOrder(
            RiskManager.entryOrderId(intent.intentId()),
            intent.intentId(),
            risk.decisionId(),
            intent.profileId(),
            intent.contractId(),
            intent.direction(),
            OrderRole.ENTRY,
            entryType(intent.entryPolicy()),
            risk.approvedQuantity(),
            intent.entryPrice(),
            intent.stopPrice(),
            intent.targetPrice(),
            null,
            decisionTime,
            availableAt,
            intent.expiresAt(),
            null,
            OrderStatus.PENDING,
            intent.evidenceIds(),
            risk.plannedRisk());
    orders.add(order);
    journal.record(
        decisionTime,
        7,
        "ORDER_SUBMITTED",
        intent.profileId(),
        intent.contractId(),
        intent.intentId(),
        order.orderId,
        "entry type=" + order.type + " price=" + order.price.toPlainString());
    return order;
  }

  List<ExecutionReport> processInterval(CandleBar bar, Instant watermark) {
    Instant start = bar.start();
    Instant end = bar.end();
    if (!end.equals(watermark)) {
      throw new IllegalStateException("interval watermark mismatch: bar end=" + end);
    }
    activateDueTargetOrders(start, watermark);
    List<ExecutionReport> reports = new ArrayList<>();
    if (ledger.hasOpenPosition()) {
      processPosition(bar, start, end, watermark, reports);
    }
    if (!ledger.hasOpenPosition()) {
      processEntries(bar, start, end, watermark, reports);
    }
    return reports;
  }

  List<ExecutionReport> cancelEntry(ProtectiveRequest request, Instant decisionTime) {
    Optional<WorkingOrder> matchingIntent =
        orders.stream()
            .filter(o -> o.role == OrderRole.ENTRY && o.intentId.equals(request.targetIntentId()))
            .findFirst();
    Optional<WorkingOrder> target =
        matchingIntent.filter(o ->
            o.profileId.equals(request.profileId()) && o.contractId.equals(request.contractId()));
    if (target.isEmpty()) {
      journal.record(
          decisionTime,
          7,
          "CANCEL_REQUEST_IGNORED",
          request.profileId(),
          request.contractId(),
          request.targetIntentId(),
          matchingIntent.map(o -> o.orderId).orElse(null),
          matchingIntent.isPresent() ? "OWNER_MISMATCH" : "TARGET_NOT_FOUND");
      return List.of();
    }
    WorkingOrder order = target.get();
    if (order.isTerminal()) {
      if (!alreadyTerminalAcknowledged.add(order.orderId)) {
        return List.of();
      }
      journal.record(
          decisionTime,
          7,
          "CANCEL_ALREADY_TERMINAL",
          request.profileId(),
          request.contractId(),
          request.targetIntentId(),
          order.orderId,
          request.reason());
      return List.of(
          feedback(
              ExecutionReportType.CANCEL_ACKNOWLEDGED,
              request.targetIntentId(),
              request.contractId(),
              null,
              0,
              "ALREADY_TERMINAL",
              decisionTime,
              "already-terminal"));
    }
    order.terminate(OrderStatus.CANCELLED, decisionTime, "CANCELLED_BY_REQUEST");
    ledger.releaseReservation(order.orderId);
    journal.record(
        decisionTime,
        7,
        "ORDER_CANCELLED",
        order.profileId,
        order.contractId,
        order.intentId,
        order.orderId,
        request.reason());
    return List.of(
        feedback(
            ExecutionReportType.CANCEL_ACKNOWLEDGED,
            order.intentId,
            order.contractId,
            null,
            0,
            "CANCELLED",
            decisionTime,
            "cancel-ack"));
  }

  void requestExit(ProtectiveRequest request, Instant decisionTime) {
    if (!ledger.hasOpenPosition()) {
      journal.record(
          decisionTime,
          7,
          "EXIT_REQUEST_IGNORED",
          request.profileId(),
          request.contractId(),
          request.targetIntentId(),
          null,
          "no open position");
      return;
    }
    TradingLedger.PositionState position = ledger.position().orElseThrow();
    if (!position.profileId.equals(request.profileId())
        || !position.contractId.equals(request.contractId())
        || (!request.targetIntentId().equals("position")
            && !position.intentId.equals(request.targetIntentId()))) {
      journal.record(
          decisionTime,
          7,
          "EXIT_REQUEST_IGNORED",
          request.profileId(),
          request.contractId(),
          request.targetIntentId(),
          null,
          "target does not match open position");
      return;
    }
    boolean exists =
        orders.stream()
            .anyMatch(o ->
                o.role == OrderRole.EXIT && o.intentId.equals(position.intentId) && o.isWorking());
    if (exists) {
      return;
    }
    String token = reasonToken(request);
    WorkingOrder exit =
        new WorkingOrder(
            "order:exit:" + position.intentId,
            position.intentId,
            position.riskDecisionId,
            position.profileId,
            position.contractId,
            position.direction,
            OrderRole.EXIT,
            OrderType.MARKET,
            position.quantity,
            null,
            null,
            null,
            token,
            decisionTime,
            decisionTime,
            null,
            decisionTime,
            OrderStatus.ACTIVE,
            position.evidenceIds,
            position.plannedRisk);
    orders.add(exit);
    journal.record(
        decisionTime,
        7,
        "EXIT_REQUESTED",
        request.profileId(),
        request.contractId(),
        position.intentId,
        exit.orderId,
        token + ":" + request.reason());
  }

  void applyTargetModification(TargetModification modification, Instant decisionTime) {
    Optional<TradingLedger.PositionState> maybePosition = ledger.position();
    if (maybePosition.isEmpty()) {
      journal.record(
          decisionTime,
          7,
          "TARGET_MODIFICATION_REJECTED",
          modification.profileId(),
          modification.contractId(),
          modification.intentId(),
          null,
          "NO_OPEN_POSITION");
      return;
    }
    TradingLedger.PositionState position = maybePosition.get();
    String rejection = targetRejection(modification, position, decisionTime);
    if (rejection != null) {
      journal.record(
          decisionTime,
          7,
          "TARGET_MODIFICATION_REJECTED",
          modification.profileId(),
          modification.contractId(),
          modification.intentId(),
          null,
          rejection);
      return;
    }
    position.targetPrice = modification.targetPrice();
    if (decisionTime.isAfter(position.targetActiveFrom)) {
      position.targetActiveFrom = decisionTime;
    }
    orders.stream()
        .filter(o -> o.role == OrderRole.PROTECTIVE_TARGET && o.intentId.equals(position.intentId))
        .filter(WorkingOrder::isWorking)
        .findFirst()
        .ifPresent(o -> {
          o.price = modification.targetPrice();
          if (decisionTime.isAfter(o.activeFrom)) {
            o.activeFrom = decisionTime;
          }
        });
    journal.record(
        decisionTime,
        7,
        "TARGET_MODIFIED",
        modification.profileId(),
        modification.contractId(),
        modification.intentId(),
        "order:target:" + position.intentId,
        modification.targetPrice().toPlainString());
  }

  void finish(Instant lastWatermark) {
    for (WorkingOrder order : orders) {
      if (!order.isWorking()) {
        continue;
      }
      if (order.role == OrderRole.ENTRY) {
        order.terminate(OrderStatus.CANCELLED_END_OF_DATA, lastWatermark, "CANCELLED_END_OF_DATA");
        ledger.releaseReservation(order.orderId);
        journal.record(
            lastWatermark,
            8,
            "ORDER_CANCELLED_END_OF_DATA",
            order.profileId,
            order.contractId,
            order.intentId,
            order.orderId,
            "pending entry cancelled at end of data");
      } else if (order.role == OrderRole.EXIT) {
        order.terminate(OrderStatus.CANCELLED_END_OF_DATA, lastWatermark, "CANCELLED_END_OF_DATA");
        journal.record(
            lastWatermark,
            8,
            "ORDER_CANCELLED_END_OF_DATA",
            order.profileId,
            order.contractId,
            order.intentId,
            order.orderId,
            "pending exit left unresolved at end of data");
      }
    }
  }

  List<WorkingOrder> workingOrders() {
    return List.copyOf(orders);
  }

  List<SimulatedOrder> orderRecords() {
    return orders.stream().map(WorkingOrder::toRecord).toList();
  }

  private void processPosition(
      CandleBar bar, Instant start, Instant end, Instant watermark, List<ExecutionReport> reports) {
    TradingLedger.PositionState position = ledger.position().orElseThrow();
    Optional<WorkingOrder> exitOrder =
        orders.stream()
            .filter(o ->
                o.role == OrderRole.EXIT && o.intentId.equals(position.intentId) && o.isWorking())
            .filter(o -> o.availableAt == null || !o.availableAt.isAfter(start))
            .findFirst();
    if (exitOrder.isPresent()) {
      WorkingOrder order = exitOrder.get();
      BigDecimal fill = adverse(bar.open(), position.direction == Direction.LONG ? -1 : 1);
      exitPosition(
          position,
          order,
          fill,
          bar.open(),
          watermark,
          start,
          end,
          "MARKET_EXIT",
          order.exitReasonToken,
          null,
          reports);
      return;
    }
    BigDecimal stop = position.stopPrice;
    BigDecimal target = position.targetPrice;
    boolean stopReachable =
        position.direction == Direction.LONG
            ? bar.low().compareTo(stop) <= 0
            : bar.high().compareTo(stop) >= 0;
    boolean targetActive = !start.isBefore(position.targetActiveFrom);
    boolean targetReachable =
        position.direction == Direction.LONG
            ? bar.high().compareTo(target) > 0
            : bar.low().compareTo(target) < 0;
    if (stopReachable) {
      BigDecimal base;
      String fillReason;
      if (position.direction == Direction.LONG) {
        base = bar.open().compareTo(stop) <= 0 ? bar.open() : stop;
        fillReason = bar.open().compareTo(stop) <= 0 ? "STOP_GAP" : "STOP";
      } else {
        base = bar.open().compareTo(stop) >= 0 ? bar.open() : stop;
        fillReason = bar.open().compareTo(stop) >= 0 ? "STOP_GAP" : "STOP";
      }
      BigDecimal fill = adverse(base, position.direction == Direction.LONG ? -1 : 1);
      String ambiguity = targetReachable && targetActive ? "STOP_FIRST_AMBIGUOUS" : null;
      WorkingOrder order = protectiveOrder(position.intentId, OrderRole.PROTECTIVE_STOP);
      exitPosition(
          position,
          order,
          fill,
          base,
          watermark,
          start,
          end,
          fillReason,
          "STOP_EXIT",
          ambiguity,
          reports);
      return;
    }
    if (targetActive && targetReachable) {
      WorkingOrder order = protectiveOrder(position.intentId, OrderRole.PROTECTIVE_TARGET);
      exitPosition(
          position,
          order,
          target,
          target,
          watermark,
          start,
          end,
          "TARGET",
          "TARGET_EXIT",
          null,
          reports);
    }
  }

  private void exitPosition(
      TradingLedger.PositionState position,
      WorkingOrder order,
      BigDecimal fillPrice,
      BigDecimal modeledPrice,
      Instant watermark,
      Instant start,
      Instant end,
      String fillReason,
      String exitReasonToken,
      String ambiguityMarker,
      List<ExecutionReport> reports) {
    order.terminate(OrderStatus.FILLED, watermark, exitReasonToken);
    ledger.applyExitFill(
        order,
        fillPrice,
        modeledPrice,
        watermark,
        start,
        end,
        "fill:exit:" + position.intentId,
        fillReason,
        exitReasonToken,
        ambiguityMarker,
        position.stopPrice,
        position.targetPrice);
    cancelProtection(position.intentId, watermark);
    journal.record(
        watermark,
        2,
        "EXIT_FILLED",
        position.profileId,
        position.contractId,
        position.intentId,
        order.orderId,
        exitReasonToken + " price=" + fillPrice.toPlainString());
    if (ambiguityMarker != null) {
      journal.record(
          watermark,
          2,
          "AMBIGUITY_RESOLVED",
          position.profileId,
          position.contractId,
          position.intentId,
          order.orderId,
          ambiguityMarker);
    }
    reports.add(
        feedback(
            ExecutionReportType.FLAT_CONFIRMED,
            position.intentId,
            position.contractId,
            fillPrice,
            position.quantity,
            exitReasonToken,
            watermark,
            "flat-" + exitReasonToken));
  }

  private void processEntries(
      CandleBar bar, Instant start, Instant end, Instant watermark, List<ExecutionReport> reports) {
    List<WorkingOrder> snapshot =
        orders.stream().filter(o -> o.role == OrderRole.ENTRY && o.isWorking()).toList();
    for (WorkingOrder order : snapshot) {
      if (order.expiresAt != null && !order.expiresAt.isAfter(start)) {
        expireEntry(order, watermark, "EXPIRED", reports);
        continue;
      }
      if (order.expiresAt != null && order.expiresAt.isBefore(end)) {
        expireEntry(order, watermark, "INTRA_BAR_EXPIRY", reports);
        continue;
      }
      if (order.availableAt.isAfter(start)) {
        continue;
      }
      Optional<EntryFill> match = matchEntry(bar, order);
      if (match.isEmpty()) {
        continue;
      }
      EntryFill entryFill = match.get();
      BigDecimal fill = entryFill.price();
      order.terminate(OrderStatus.FILLED, watermark, entryFill.reason());
      ledger.applyEntryFill(
          order,
          fill,
          entryFill.modeled(),
          watermark,
          start,
          end,
          "fill:entry:" + order.intentId,
          entryFill.reason());
      journal.record(
          watermark,
          2,
          "ENTRY_FILLED",
          order.profileId,
          order.contractId,
          order.intentId,
          order.orderId,
          entryFill.reason() + " price=" + fill.toPlainString());
      WorkingOrder stopOrder =
          createProtective(
              order,
              OrderRole.PROTECTIVE_STOP,
              OrderType.STOP,
              order.stopPrice,
              OrderStatus.ACTIVE,
              watermark);
      WorkingOrder targetOrder =
          createProtective(
              order,
              OrderRole.PROTECTIVE_TARGET,
              OrderType.LIMIT,
              order.targetPrice,
              OrderStatus.PENDING,
              watermark);
      reports.add(
          feedback(
              ExecutionReportType.FULL_FILL,
              order.intentId,
              order.contractId,
              fill,
              order.quantity,
              "FULL_FILL",
              watermark,
              "full-fill"));
      TradingLedger.PositionState position = ledger.position().orElseThrow();
      boolean stopReached =
          position.direction == Direction.LONG
              ? bar.low().compareTo(position.stopPrice) <= 0
              : bar.high().compareTo(position.stopPrice) >= 0;
      if (stopReached) {
        BigDecimal stopFill =
            adverse(position.stopPrice, position.direction == Direction.LONG ? -1 : 1);
        exitPosition(
            position,
            stopOrder,
            stopFill,
            position.stopPrice,
            watermark,
            start,
            end,
            "SAME_INTERVAL_STOP",
            "STOP_EXIT",
            "SAME_INTERVAL_PROTECTION",
            reports);
        targetOrder.terminate(OrderStatus.CANCELLED_ON_FLAT, watermark, "CANCELLED_ON_FLAT");
      }
    }
  }

  private Optional<EntryFill> matchEntry(CandleBar bar, WorkingOrder order) {
    BigDecimal price = order.price;
    int sign = order.direction == Direction.LONG ? 1 : -1;
    return switch (order.type) {
      case MARKET -> Optional.of(new EntryFill(bar.open(), adverse(bar.open(), sign), "MARKET"));
      case STOP -> {
        boolean triggered =
            order.direction == Direction.LONG
                ? bar.high().compareTo(price) >= 0
                : bar.low().compareTo(price) <= 0;
        if (!triggered) {
          yield Optional.empty();
        }
        BigDecimal base;
        if (order.direction == Direction.LONG) {
          base = bar.open().compareTo(price) >= 0 ? bar.open() : price;
        } else {
          base = bar.open().compareTo(price) <= 0 ? bar.open() : price;
        }
        yield Optional.of(
            new EntryFill(
                base, adverse(base, sign), base.compareTo(price) == 0 ? "STOP" : "STOP_GAP"));
      }
      case LIMIT -> {
        boolean fills =
            order.direction == Direction.LONG
                ? bar.low().compareTo(price) < 0
                : bar.high().compareTo(price) > 0;
        yield fills ? Optional.of(new EntryFill(price, price, "LIMIT")) : Optional.empty();
      }
    };
  }

  private void expireEntry(
      WorkingOrder order, Instant watermark, String reason, List<ExecutionReport> reports) {
    order.terminate(OrderStatus.EXPIRED, watermark, reason);
    ledger.releaseReservation(order.orderId);
    journal.record(
        watermark,
        2,
        "ORDER_EXPIRED",
        order.profileId,
        order.contractId,
        order.intentId,
        order.orderId,
        reason);
    reports.add(
        feedback(
            ExecutionReportType.CANCEL_ACKNOWLEDGED,
            order.intentId,
            order.contractId,
            null,
            0,
            reason,
            watermark,
            "expiry-" + reason));
  }

  private WorkingOrder createProtective(
      WorkingOrder entry,
      OrderRole role,
      OrderType type,
      BigDecimal price,
      OrderStatus status,
      Instant fillWatermark) {
    WorkingOrder order =
        new WorkingOrder(
            "order:" + (role == OrderRole.PROTECTIVE_STOP ? "stop:" : "target:") + entry.intentId,
            entry.intentId,
            entry.riskDecisionId,
            entry.profileId,
            entry.contractId,
            entry.direction,
            role,
            type,
            entry.quantity,
            price,
            null,
            null,
            null,
            fillWatermark,
            fillWatermark,
            null,
            fillWatermark,
            status,
            entry.evidenceIds,
            entry.plannedRisk);
    orders.add(order);
    journal.record(
        fillWatermark,
        2,
        "PROTECTIVE_ORDER_ATTACHED",
        entry.profileId,
        entry.contractId,
        entry.intentId,
        order.orderId,
        role + " price=" + price.toPlainString());
    return order;
  }

  private WorkingOrder protectiveOrder(String intentId, OrderRole role) {
    return orders.stream()
        .filter(o -> o.intentId.equals(intentId) && o.role == role && o.isWorking())
        .findFirst()
        .orElseThrow(
            () -> new IllegalStateException(role + " order is not working for " + intentId));
  }

  private void cancelProtection(String intentId, Instant watermark) {
    for (WorkingOrder order : orders) {
      if (order.intentId.equals(intentId)
          && (order.role == OrderRole.PROTECTIVE_STOP || order.role == OrderRole.PROTECTIVE_TARGET)
          && order.isWorking()) {
        order.terminate(OrderStatus.CANCELLED_ON_FLAT, watermark, "CANCELLED_ON_FLAT");
        journal.record(
            watermark,
            2,
            "PROTECTIVE_CANCELLED",
            order.profileId,
            order.contractId,
            order.intentId,
            order.orderId,
            "CANCELLED_ON_FLAT");
      }
    }
  }

  private void activateDueTargetOrders(Instant intervalStart, Instant watermark) {
    for (WorkingOrder order : orders) {
      if (order.role == OrderRole.PROTECTIVE_TARGET
          && order.status == OrderStatus.PENDING
          && order.activeFrom != null
          && !intervalStart.isBefore(order.activeFrom)) {
        order.status = OrderStatus.ACTIVE;
        journal.record(
            watermark,
            2,
            "PROTECTIVE_TARGET_ACTIVE",
            order.profileId,
            order.contractId,
            order.intentId,
            order.orderId,
            "target active");
      }
    }
  }

  private BigDecimal adverse(BigDecimal price, int sideSign) {
    BigDecimal move =
        instrument
            .tickSize()
            .multiply(BigDecimal.valueOf(config.slippageTicksPerMarketOrStopFill()));
    return sideSign > 0 ? price.add(move) : price.subtract(move);
  }

  private ExecutionReport feedback(
      ExecutionReportType type,
      String intentId,
      String contractId,
      BigDecimal price,
      int quantity,
      String reason,
      Instant watermark,
      String key) {
    return new ExecutionReport(
        "report:" + key + ":" + (++reportCounter),
        intentId,
        contractId,
        type,
        price,
        quantity,
        reason,
        watermark);
  }

  private OrderType entryType(String entryPolicy) {
    return switch (entryPolicy) {
      case RiskManager.MARKET -> OrderType.MARKET;
      case RiskManager.RESTING_STOP -> OrderType.STOP;
      case RiskManager.RESTING_LIMIT -> OrderType.LIMIT;
      default -> throw new IllegalArgumentException("unsupported entry policy: " + entryPolicy);
    };
  }

  private String reasonToken(ProtectiveRequest request) {
    String reason =
        request.reason() == null ? "" : request.reason().toLowerCase(java.util.Locale.ROOT);
    return reason.contains("flatten") ? "STRATEGY_FLATTEN" : "MANAGEMENT_EXIT";
  }

  private String targetRejection(
      TargetModification modification, TradingLedger.PositionState position, Instant decisionTime) {
    if (!position.profileId.equals(modification.profileId())
        || !position.contractId.equals(modification.contractId())
        || !position.intentId.equals(modification.intentId())) {
      return "TARGET_MISMATCH";
    }
    if (modification.targetPrice().remainder(instrument.tickSize()).signum() != 0) {
      return "OFF_TICK_TARGET";
    }
    if (position.direction == Direction.LONG
        && modification.targetPrice().compareTo(position.entryPrice) <= 0) {
      return "TARGET_WRONG_SIDE";
    }
    if (position.direction == Direction.SHORT
        && modification.targetPrice().compareTo(position.entryPrice) >= 0) {
      return "TARGET_WRONG_SIDE";
    }
    if (modification.availableAt().isAfter(decisionTime)) {
      return "FUTURE_AVAILABILITY";
    }
    return null;
  }

  private record EntryFill(BigDecimal modeled, BigDecimal price, String reason) {}
}
