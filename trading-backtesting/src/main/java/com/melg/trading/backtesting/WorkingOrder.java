package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.OrderType;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Mutable per-run order state converted to an immutable report record when published. */
final class WorkingOrder {
  final String orderId;
  final String intentId;
  final String riskDecisionId;
  final String profileId;
  final String contractId;
  final Direction direction;
  final OrderRole role;
  final OrderType type;
  final int quantity;
  BigDecimal price;
  final BigDecimal stopPrice;
  final BigDecimal targetPrice;
  final String exitReasonToken;
  final Instant submittedAt;
  final Instant availableAt;
  final Instant expiresAt;
  Instant activeFrom;
  final List<String> evidenceIds;
  final BigDecimal plannedRisk;
  OrderStatus status;
  Instant terminalAt;
  String terminalReason;

  WorkingOrder(
      String orderId,
      String intentId,
      String riskDecisionId,
      String profileId,
      String contractId,
      Direction direction,
      OrderRole role,
      OrderType type,
      int quantity,
      BigDecimal price,
      BigDecimal stopPrice,
      BigDecimal targetPrice,
      String exitReasonToken,
      Instant submittedAt,
      Instant availableAt,
      Instant expiresAt,
      Instant activeFrom,
      OrderStatus status,
      List<String> evidenceIds,
      BigDecimal plannedRisk) {
    this.orderId = orderId;
    this.intentId = intentId;
    this.riskDecisionId = riskDecisionId;
    this.profileId = profileId;
    this.contractId = contractId;
    this.direction = direction;
    this.role = role;
    this.type = type;
    this.quantity = quantity;
    this.price = price;
    this.stopPrice = stopPrice;
    this.targetPrice = targetPrice;
    this.exitReasonToken = exitReasonToken;
    this.submittedAt = submittedAt;
    this.availableAt = availableAt;
    this.expiresAt = expiresAt;
    this.activeFrom = activeFrom;
    this.status = status;
    this.evidenceIds = List.copyOf(evidenceIds);
    this.plannedRisk = plannedRisk;
  }

  boolean isTerminal() {
    return status != OrderStatus.PENDING && status != OrderStatus.ACTIVE;
  }

  boolean isWorking() {
    return !isTerminal();
  }

  void terminate(OrderStatus status, Instant watermark, String reason) {
    this.status = status;
    this.terminalAt = watermark;
    this.terminalReason = reason;
  }

  SimulatedOrder toRecord() {
    return new SimulatedOrder(
        orderId,
        intentId,
        riskDecisionId,
        profileId,
        contractId,
        direction,
        role,
        type,
        quantity,
        price,
        submittedAt,
        availableAt,
        expiresAt,
        activeFrom,
        status,
        terminalAt,
        terminalReason,
        evidenceIds,
        plannedRisk);
  }
}
