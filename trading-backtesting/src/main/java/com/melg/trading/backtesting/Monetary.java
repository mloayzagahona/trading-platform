package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.InstrumentFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact-decimal fixed-scale helpers for prices, money, and ratio metrics. */
final class Monetary {
  static final int MONEY_SCALE = 2;
  static final int PERCENT_SCALE = 4;
  static final int RATIO_SCALE = 6;
  private static final int INTERMEDIATE_SCALE = 10;
  static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(MONEY_SCALE);
  static final BigDecimal ZERO_RATIO = BigDecimal.ZERO.setScale(RATIO_SCALE);
  static final BigDecimal ZERO_PERCENT = BigDecimal.ZERO.setScale(PERCENT_SCALE);

  private Monetary() {}

  static BigDecimal money(BigDecimal value) {
    return normalize(value.setScale(MONEY_SCALE, RoundingMode.HALF_UP));
  }

  static BigDecimal ratio(BigDecimal value) {
    return normalize(value.setScale(RATIO_SCALE, RoundingMode.HALF_UP));
  }

  static BigDecimal percent(BigDecimal value) {
    return normalize(value.setScale(PERCENT_SCALE, RoundingMode.HALF_UP));
  }

  static BigDecimal intermediate(BigDecimal value) {
    return normalize(value.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP));
  }

  static BigDecimal tickValue(InstrumentFacts instrument, int quantity) {
    return instrument
        .tickSize()
        .multiply(instrument.pointValue())
        .multiply(BigDecimal.valueOf(quantity));
  }

  static BigDecimal spreadTotal(InstrumentFacts instrument, int spreadTicks, int quantity) {
    return money(tickValue(instrument, quantity).multiply(BigDecimal.valueOf(spreadTicks)));
  }

  static BigDecimal entrySpreadShare(InstrumentFacts instrument, int spreadTicks, int quantity) {
    BigDecimal total = spreadTotal(instrument, spreadTicks, quantity);
    return money(total.divide(BigDecimal.valueOf(2), MONEY_SCALE, RoundingMode.HALF_UP));
  }

  static BigDecimal exitSpreadShare(
      InstrumentFacts instrument, int spreadTicks, int quantity, BigDecimal entrySpread) {
    return normalize(spreadTotal(instrument, spreadTicks, quantity).subtract(entrySpread));
  }

  static BigDecimal priceDifferenceValue(
      InstrumentFacts instrument, BigDecimal first, BigDecimal second, int quantity) {
    return first
        .subtract(second)
        .multiply(instrument.pointValue())
        .multiply(BigDecimal.valueOf(quantity));
  }

  static String plain(BigDecimal value) {
    return value == null ? "" : normalize(value).toPlainString();
  }

  private static BigDecimal normalize(BigDecimal value) {
    return value.signum() == 0 ? BigDecimal.ZERO.setScale(value.scale()) : value;
  }
}
