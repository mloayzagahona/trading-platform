package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Resolved historical contract metadata for the exact Massive product/ticker and as-of date. */
public record MassiveContract(
    String productCode,
    String root,
    String groupCode,
    String ticker,
    String venue,
    String contractId,
    BigDecimal tickSize,
    BigDecimal multiplier,
    String currency,
    LocalDate firstTradeDate,
    LocalDate lastTradeDate,
    LocalDate settlementDate,
    LocalDate asOfDate,
    boolean active,
    List<LocalDate> tradeDates) {
  public MassiveContract {
    requireNonBlank(productCode, "productCode");
    requireNonBlank(root, "root");
    requireNonBlank(ticker, "ticker");
    requireNonBlank(venue, "venue");
    requireNonBlank(contractId, "contractId");
    requireNonBlank(currency, "currency");
    Objects.requireNonNull(tickSize, "tickSize");
    Objects.requireNonNull(multiplier, "multiplier");
    Objects.requireNonNull(firstTradeDate, "firstTradeDate");
    Objects.requireNonNull(lastTradeDate, "lastTradeDate");
    Objects.requireNonNull(settlementDate, "settlementDate");
    Objects.requireNonNull(asOfDate, "asOfDate");
    Objects.requireNonNull(tradeDates, "tradeDates");
    if (tickSize.signum() <= 0 || multiplier.signum() <= 0) {
      throw new IllegalArgumentException("tickSize and multiplier must be positive");
    }
    if (firstTradeDate.isAfter(lastTradeDate)
        || firstTradeDate.isAfter(settlementDate)
        || lastTradeDate.isAfter(settlementDate)) {
      throw new IllegalArgumentException("contract dates are inconsistent");
    }
    if (tradeDates.isEmpty()) {
      throw new IllegalArgumentException("tradeDates must not be empty");
    }
    tradeDates = List.copyOf(tradeDates);
  }

  public ContractCandidate candidate() {
    return new ContractCandidate(
        root,
        venue,
        contractId,
        ticker,
        settlementDate,
        tickSize,
        tradeDates,
        currency,
        multiplier);
  }

  private static void requireNonBlank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
