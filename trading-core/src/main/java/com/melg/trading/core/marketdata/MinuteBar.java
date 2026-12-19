package com.melg.trading.core.marketdata;

import com.melg.trading.core.Timeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** A single M1 raw bar. {@code barEnd} must be exactly {@code barStart} + 60 seconds. */
public record MinuteBar(
    String contractId,
    Timeframe timeframe,
    Instant barStart,
    Instant barEnd,
    BigDecimal open,
    BigDecimal high,
    BigDecimal low,
    BigDecimal close,
    long volume,
    BigDecimal dollarVolume,
    Long tradeCount,
    int sourceBarCount,
    int expectedTradingMinutes,
    int observedMinutes,
    int verifiedNoTradeMinutes,
    Quality quality,
    String source) {
  public MinuteBar {
    Objects.requireNonNull(contractId, "contractId");
    Objects.requireNonNull(timeframe, "timeframe");
    Objects.requireNonNull(barStart, "barStart");
    Objects.requireNonNull(barEnd, "barEnd");
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(high, "high");
    Objects.requireNonNull(low, "low");
    Objects.requireNonNull(close, "close");
    Objects.requireNonNull(quality, "quality");
    Objects.requireNonNull(source, "source");
  }
}
