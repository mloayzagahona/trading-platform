package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Validates constructible intentions, computes frozen planned risk, and reserves risk. */
final class RiskManager {
  static final String MARKET = "MARKET";
  static final String RESTING_STOP = "RESTING_STOP";
  static final String RESTING_LIMIT = "RESTING_LIMIT";
  private static final Set<String> SUPPORTED_POLICIES = Set.of(MARKET, RESTING_STOP, RESTING_LIMIT);

  private final BacktestConfiguration config;
  private final InstrumentFacts instrument;
  private final Set<String> processedIntentIds = new HashSet<>();
  private long decisionCounter;

  RiskManager(BacktestConfiguration config, InstrumentFacts instrument) {
    this.config = Objects.requireNonNull(config, "config");
    this.instrument = Objects.requireNonNull(instrument, "instrument");
  }

  static String entryOrderId(String intentId) {
    return "order:entry:" + intentId;
  }

  RiskDecision validate(
      TradeIntent intent,
      String profileId,
      Instant watermark,
      TradingLedger ledger,
      BigDecimal markPrice) {
    Objects.requireNonNull(intent, "intent");
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(ledger, "ledger");
    Objects.requireNonNull(markPrice, "markPrice");
    String decisionId = "risk:decision:" + (++decisionCounter);
    if (!processedIntentIds.add(intent.intentId())) {
      return reject(
          decisionId, intent, profileId, watermark, "DUPLICATE_INTENT", Monetary.ZERO_MONEY);
    }
    if (!SUPPORTED_POLICIES.contains(intent.entryPolicy())) {
      return reject(
          decisionId,
          intent,
          profileId,
          watermark,
          "UNSUPPORTED_ENTRY_POLICY",
          Monetary.ZERO_MONEY);
    }
    if (!instrument.contractId().equals(intent.contractId())) {
      return reject(
          decisionId, intent, profileId, watermark, "CONTRACT_MISMATCH", Monetary.ZERO_MONEY);
    }
    if (intent.quantity() != config.quantity()) {
      return reject(
          decisionId, intent, profileId, watermark, "QUANTITY_MISMATCH", Monetary.ZERO_MONEY);
    }
    if (!tickAligned(intent.entryPrice())
        || !tickAligned(intent.stopPrice())
        || !tickAligned(intent.targetPrice())) {
      return reject(
          decisionId, intent, profileId, watermark, "OFF_TICK_PRICE", Monetary.ZERO_MONEY);
    }
    if (intent.availableAt().isAfter(watermark)) {
      return reject(
          decisionId, intent, profileId, watermark, "INTENT_NOT_AVAILABLE", Monetary.ZERO_MONEY);
    }
    if (!intent.expiresAt().isAfter(watermark)) {
      return reject(
          decisionId, intent, profileId, watermark, "EXPIRED_INTENT", Monetary.ZERO_MONEY);
    }
    BigDecimal plannedRisk = plannedRisk(intent);
    if (plannedRisk.signum() <= 0) {
      return reject(
          decisionId, intent, profileId, watermark, "PLANNED_RISK_TOO_SMALL", plannedRisk);
    }
    if (ledger.isExposed(intent.contractId())) {
      return reject(decisionId, intent, profileId, watermark, "EXPOSURE_LIMIT", plannedRisk);
    }
    BigDecimal equity = ledger.equityAt(markPrice);
    if (equity.signum() <= 0) {
      return reject(decisionId, intent, profileId, watermark, "NONPOSITIVE_EQUITY", plannedRisk);
    }
    if (config.maxRiskPerTrade() != null && plannedRisk.compareTo(config.maxRiskPerTrade()) > 0) {
      return reject(decisionId, intent, profileId, watermark, "RISK_CAP_EXCEEDED", plannedRisk);
    }
    if (plannedRisk.compareTo(ledger.availableRisk(markPrice)) > 0) {
      return reject(
          decisionId, intent, profileId, watermark, "INSUFFICIENT_RISK_CAPACITY", plannedRisk);
    }
    ledger.reserve(entryOrderId(intent.intentId()), intent.contractId(), plannedRisk);
    return new RiskDecision(
        decisionId,
        intent.intentId(),
        profileId,
        intent.contractId(),
        watermark,
        RiskDecision.RiskStatus.ACCEPTED,
        "ACCEPTED",
        config.quantity(),
        plannedRisk);
  }

  void recordProcessedIntent(String intentId) {
    processedIntentIds.add(intentId);
  }

  BigDecimal plannedRisk(TradeIntent intent) {
    BigDecimal priceRisk =
        intent
            .entryPrice()
            .subtract(intent.stopPrice())
            .abs()
            .multiply(instrument.pointValue())
            .multiply(BigDecimal.valueOf(intent.quantity()));
    BigDecimal feesRoundTrip =
        config
            .feePerContractPerSide()
            .multiply(BigDecimal.valueOf(intent.quantity()))
            .multiply(BigDecimal.valueOf(2));
    BigDecimal spreadRoundTrip =
        Monetary.spreadTotal(instrument, config.spreadTicks(), intent.quantity());
    int entryLegs = RESTING_LIMIT.equals(intent.entryPolicy()) ? 0 : 1;
    BigDecimal slippageLeg =
        Monetary.tickValue(instrument, intent.quantity())
            .multiply(BigDecimal.valueOf(config.slippageTicksPerMarketOrStopFill()));
    BigDecimal slippage = slippageLeg.multiply(BigDecimal.valueOf(entryLegs + 1));
    return Monetary.money(priceRisk.add(feesRoundTrip).add(spreadRoundTrip).add(slippage));
  }

  private RiskDecision reject(
      String decisionId,
      TradeIntent intent,
      String profileId,
      Instant watermark,
      String reason,
      BigDecimal plannedRisk) {
    return new RiskDecision(
        decisionId,
        intent.intentId(),
        profileId,
        intent.contractId(),
        watermark,
        RiskDecision.RiskStatus.REJECTED,
        reason,
        0,
        Monetary.money(plannedRisk));
  }

  private boolean tickAligned(BigDecimal price) {
    return price.remainder(instrument.tickSize()).compareTo(BigDecimal.ZERO) == 0;
  }
}
