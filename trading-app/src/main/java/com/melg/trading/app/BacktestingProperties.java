package com.melg.trading.app;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.marketdata.MarketDataInputException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Strict {@code trading.backtesting} configuration surface for P4 runs. */
@ConfigurationProperties(prefix = BacktestingProperties.PREFIX, ignoreUnknownFields = false)
record BacktestingProperties(
    String initialCapital,
    Integer quantity,
    Integer maxPositionsPerInstrument,
    Integer maxPendingEntriesPerInstrument,
    String feePerContractPerSide,
    Integer slippageTicksPerMarketOrStopFill,
    Integer spreadTicks,
    String priceReference,
    String ambiguousExitPolicy,
    String limitFillPolicy,
    String endOfDataPolicy,
    String conflictPolicy,
    String maxRiskPerTrade,
    String evaluationStart) {
  static final String PREFIX = "trading.backtesting";
  private static final List<String> KNOWN_KEYS =
      List.of(
          "initial-capital",
          "quantity",
          "max-positions-per-instrument",
          "max-pending-entries-per-instrument",
          "fee-per-contract-per-side",
          "slippage-ticks-per-market-or-stop-fill",
          "spread-ticks",
          "price-reference",
          "ambiguous-exit-policy",
          "limit-fill-policy",
          "end-of-data-policy",
          "conflict-policy",
          "max-risk-per-trade",
          "evaluation-start");

  BacktestingProperties {
    requirePositiveMoney(initialCapital, "initial-capital");
    requirePositiveInt(quantity, "quantity");
    requireEqualsOne(maxPositionsPerInstrument, "max-positions-per-instrument");
    requireEqualsOne(maxPendingEntriesPerInstrument, "max-pending-entries-per-instrument");
    requireNonnegativeMoney(feePerContractPerSide, "fee-per-contract-per-side");
    requireNonnegativeInt(
        slippageTicksPerMarketOrStopFill, "slippage-ticks-per-market-or-stop-fill");
    requireNonnegativeInt(spreadTicks, "spread-ticks");
    requireToken(priceReference, BacktestConfiguration.TRADE_PRICE_PROXY, "price-reference");
    requireToken(ambiguousExitPolicy, BacktestConfiguration.STOP_FIRST, "ambiguous-exit-policy");
    requireToken(limitFillPolicy, BacktestConfiguration.STRICT_TRADE_THROUGH, "limit-fill-policy");
    requireToken(endOfDataPolicy, BacktestConfiguration.MARK_OPEN_AND_FLAG, "end-of-data-policy");
    requireToken(conflictPolicy, BacktestConfiguration.REJECT_OPPOSING, "conflict-policy");
    if (maxRiskPerTrade != null && !maxRiskPerTrade.isBlank()) {
      requirePositiveMoney(maxRiskPerTrade, "max-risk-per-trade");
    } else {
      maxRiskPerTrade = null;
    }
    if (evaluationStart != null && !evaluationStart.isBlank()) {
      requireEvaluationStart(evaluationStart);
    } else {
      evaluationStart = null;
    }
  }

  static void rejectUnknownKeys(Map<String, ?> raw) {
    for (String key : raw.keySet()) {
      String normalized = kebabCase(key);
      if (!KNOWN_KEYS.contains(normalized)) {
        throw MarketDataInputException.forProperty(
            PREFIX + "." + key, "unknown backtesting property");
      }
    }
  }

  BacktestConfiguration toConfiguration() {
    try {
      return new BacktestConfiguration(
          decimal(initialCapital, "initial-capital"),
          quantity,
          maxPositionsPerInstrument,
          maxPendingEntriesPerInstrument,
          decimal(feePerContractPerSide, "fee-per-contract-per-side"),
          slippageTicksPerMarketOrStopFill,
          spreadTicks,
          priceReference,
          ambiguousExitPolicy,
          limitFillPolicy,
          endOfDataPolicy,
          conflictPolicy,
          maxRiskPerTrade == null ? null : decimal(maxRiskPerTrade, "max-risk-per-trade"),
          evaluationStart == null ? null : requireEvaluationStart(evaluationStart));
    } catch (IllegalArgumentException e) {
      throw MarketDataInputException.forProperty(PREFIX, e.getMessage());
    }
  }

  private static Instant requireEvaluationStart(String value) {
    Instant instant;
    try {
      instant = OffsetDateTime.parse(value).toInstant();
    } catch (RuntimeException e) {
      throw MarketDataInputException.forProperty(
          PREFIX + ".evaluation-start", "must be an offset-bearing ISO-8601 instant: " + value);
    }
    if (instant.getNano() != 0 || instant.getEpochSecond() % 60 != 0) {
      throw MarketDataInputException.forProperty(
          PREFIX + ".evaluation-start", "must be minute-aligned UTC: " + value);
    }
    return instant;
  }

  private static void requirePositiveMoney(String value, String property) {
    requireMoney(value, property, true);
  }

  private static void requireNonnegativeMoney(String value, String property) {
    requireMoney(value, property, false);
  }

  private static void requireMoney(String value, String property, boolean positive) {
    if (value == null || value.isBlank()) {
      throw missing(property);
    }
    BigDecimal parsed;
    try {
      parsed = new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "invalid decimal: " + value);
    }
    if (positive ? parsed.signum() <= 0 : parsed.signum() < 0) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property,
          (positive ? "must be positive: " : "must not be negative: ") + value);
    }
    if (parsed.scale() > 2) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "allows at most two decimal places: " + value);
    }
  }

  private static void requirePositiveInt(Integer value, String property) {
    if (value == null) {
      throw missing(property);
    }
    if (value <= 0) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "must be positive: " + value);
    }
  }

  private static void requireNonnegativeInt(Integer value, String property) {
    if (value == null) {
      throw missing(property);
    }
    if (value < 0) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "must not be negative: " + value);
    }
  }

  private static void requireEqualsOne(Integer value, String property) {
    if (value == null) {
      throw missing(property);
    }
    if (value != 1) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "must be 1 in POC: " + value);
    }
  }

  private static void requireToken(String value, String expected, String property) {
    if (value == null || value.isBlank()) {
      throw missing(property);
    }
    if (!expected.equals(value)) {
      throw MarketDataInputException.forProperty(
          PREFIX + "." + property, "must be " + expected + " in POC but was: " + value);
    }
  }

  private static BigDecimal decimal(String value, String property) {
    return new BigDecimal(value);
  }

  private static MarketDataInputException missing(String property) {
    return MarketDataInputException.forProperty(
        PREFIX + "." + property, "backtesting requires " + property);
  }

  private static String kebabCase(String value) {
    return value.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase(java.util.Locale.ROOT);
  }
}
