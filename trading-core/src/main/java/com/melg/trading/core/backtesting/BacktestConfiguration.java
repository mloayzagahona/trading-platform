package com.melg.trading.core.backtesting;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Validated immutable P4 backtesting configuration and its path-free canonical identity. */
public record BacktestConfiguration(
    BigDecimal initialCapital,
    int quantity,
    int maxPositionsPerInstrument,
    int maxPendingEntriesPerInstrument,
    BigDecimal feePerContractPerSide,
    int slippageTicksPerMarketOrStopFill,
    int spreadTicks,
    String priceReference,
    String ambiguousExitPolicy,
    String limitFillPolicy,
    String endOfDataPolicy,
    String conflictPolicy,
    BigDecimal maxRiskPerTrade,
    Instant evaluationStart) {
  public static final String TRADE_PRICE_PROXY = "TRADE_PRICE_PROXY";
  public static final String STOP_FIRST = "STOP_FIRST";
  public static final String STRICT_TRADE_THROUGH = "STRICT_TRADE_THROUGH";
  public static final String MARK_OPEN_AND_FLAG = "MARK_OPEN_AND_FLAG";
  public static final String REJECT_OPPOSING = "REJECT_OPPOSING";

  public BacktestConfiguration {
    requirePositiveMoney(initialCapital, "initialCapital");
    if (quantity <= 0) {
      throw new IllegalArgumentException("quantity must be positive: " + quantity);
    }
    if (maxPositionsPerInstrument != 1) {
      throw new IllegalArgumentException(
          "maxPositionsPerInstrument must be 1 in POC: " + maxPositionsPerInstrument);
    }
    if (maxPendingEntriesPerInstrument != 1) {
      throw new IllegalArgumentException(
          "maxPendingEntriesPerInstrument must be 1 in POC: " + maxPendingEntriesPerInstrument);
    }
    requireNonnegativeMoney(feePerContractPerSide, "feePerContractPerSide");
    if (slippageTicksPerMarketOrStopFill < 0) {
      throw new IllegalArgumentException("slippageTicksPerMarketOrStopFill must not be negative");
    }
    if (spreadTicks < 0) {
      throw new IllegalArgumentException("spreadTicks must not be negative");
    }
    requireToken(priceReference, TRADE_PRICE_PROXY, "priceReference");
    requireToken(ambiguousExitPolicy, STOP_FIRST, "ambiguousExitPolicy");
    requireToken(limitFillPolicy, STRICT_TRADE_THROUGH, "limitFillPolicy");
    requireToken(endOfDataPolicy, MARK_OPEN_AND_FLAG, "endOfDataPolicy");
    requireToken(conflictPolicy, REJECT_OPPOSING, "conflictPolicy");
    if (maxRiskPerTrade != null) {
      requirePositiveMoney(maxRiskPerTrade, "maxRiskPerTrade");
    }
  }

  public BacktestConfiguration(
      BigDecimal initialCapital,
      int quantity,
      int maxPositionsPerInstrument,
      int maxPendingEntriesPerInstrument,
      BigDecimal feePerContractPerSide,
      int slippageTicksPerMarketOrStopFill,
      int spreadTicks,
      String priceReference,
      String ambiguousExitPolicy,
      String limitFillPolicy,
      String endOfDataPolicy,
      String conflictPolicy,
      BigDecimal maxRiskPerTrade) {
    this(
        initialCapital,
        quantity,
        maxPositionsPerInstrument,
        maxPendingEntriesPerInstrument,
        feePerContractPerSide,
        slippageTicksPerMarketOrStopFill,
        spreadTicks,
        priceReference,
        ambiguousExitPolicy,
        limitFillPolicy,
        endOfDataPolicy,
        conflictPolicy,
        maxRiskPerTrade,
        null);
  }

  /** Deterministic path-free rendering of the semantic configuration. */
  public String canonicalText() {
    String text =
        String.join(
            "\n",
            "ambiguousExitPolicy=" + ambiguousExitPolicy,
            "conflictPolicy=" + conflictPolicy,
            "endOfDataPolicy=" + endOfDataPolicy,
            "feePerContractPerSide=" + money(feePerContractPerSide),
            "initialCapital=" + money(initialCapital),
            "limitFillPolicy=" + limitFillPolicy,
            "maxPendingEntriesPerInstrument=" + maxPendingEntriesPerInstrument,
            "maxPositionsPerInstrument=" + maxPositionsPerInstrument,
            "maxRiskPerTrade=" + (maxRiskPerTrade == null ? "<none>" : money(maxRiskPerTrade)),
            "priceReference=" + priceReference,
            "quantity=" + quantity,
            "slippageTicksPerMarketOrStopFill=" + slippageTicksPerMarketOrStopFill,
            "spreadTicks=" + spreadTicks);
    return evaluationStart == null ? text : text + "\nevaluationStart=" + evaluationStart;
  }

  private static String money(BigDecimal value) {
    return value.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString();
  }

  private static void requirePositiveMoney(BigDecimal value, String name) {
    Objects.requireNonNull(value, name);
    if (value.signum() <= 0) {
      throw new IllegalArgumentException(name + " must be positive: " + value);
    }
    if (value.scale() > 2) {
      throw new IllegalArgumentException(name + " allows at most two decimal places: " + value);
    }
  }

  private static void requireNonnegativeMoney(BigDecimal value, String name) {
    Objects.requireNonNull(value, name);
    if (value.signum() < 0) {
      throw new IllegalArgumentException(name + " must not be negative: " + value);
    }
    if (value.scale() > 2) {
      throw new IllegalArgumentException(name + " allows at most two decimal places: " + value);
    }
  }

  private static void requireToken(String value, String expected, String name) {
    if (!expected.equals(value)) {
      throw new IllegalArgumentException(
          name + " must be " + expected + " in POC but was: " + value);
    }
  }
}
