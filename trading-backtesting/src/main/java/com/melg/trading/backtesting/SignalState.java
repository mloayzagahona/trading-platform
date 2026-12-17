package com.melg.trading.backtesting;

import com.melg.trading.backtesting.reporting.SignalRow;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Mutable report row assembled as arbitration, risk, and order linkage become known. */
final class SignalState {
  final Instant watermark;
  final String profileId;
  final String contractId;
  final String intentId;
  final Direction direction;
  final String entryPolicy;
  final BigDecimal entryPrice;
  final BigDecimal stopPrice;
  final BigDecimal targetPrice;
  final int quantity;
  final Instant availableAt;
  final Instant expiresAt;
  final String setupId;
  final List<String> evidenceIds;
  String arbitrationStatus;
  String riskDecisionId;
  String riskStatus;
  String rejectionReason;
  String orderId;

  SignalState(Instant watermark, String profileId, TradeIntent intent) {
    this.watermark = watermark;
    this.profileId = profileId;
    this.contractId = intent.contractId();
    this.intentId = intent.intentId();
    this.direction = intent.direction();
    this.entryPolicy = intent.entryPolicy();
    this.entryPrice = intent.entryPrice();
    this.stopPrice = intent.stopPrice();
    this.targetPrice = intent.targetPrice();
    this.quantity = intent.quantity();
    this.availableAt = intent.availableAt();
    this.expiresAt = intent.expiresAt();
    this.setupId = intent.setupId();
    this.evidenceIds = intent.evidenceIds();
  }

  SignalRow toRow() {
    return new SignalRow(
        watermark,
        profileId,
        contractId,
        intentId,
        direction,
        entryPolicy,
        entryPrice,
        stopPrice,
        targetPrice,
        quantity,
        availableAt,
        expiresAt,
        setupId,
        evidenceIds,
        arbitrationStatus,
        riskDecisionId,
        riskStatus,
        rejectionReason,
        orderId);
  }
}
