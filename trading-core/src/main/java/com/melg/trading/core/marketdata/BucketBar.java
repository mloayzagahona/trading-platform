package com.melg.trading.core.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Reduced exact OHLCV bar for one mapped bucket; availability equals the actual exclusive end. */
public record BucketBar(
    BucketMapping.Key key,
    Instant actualEnd,
    BigDecimal open,
    BigDecimal high,
    BigDecimal low,
    BigDecimal close,
    long volume,
    BigDecimal dollarVolume,
    Long tradeCount) {
  public BucketBar {
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(actualEnd, "actualEnd");
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(high, "high");
    Objects.requireNonNull(low, "low");
    Objects.requireNonNull(close, "close");
  }

  public Instant availability() {
    return actualEnd;
  }
}
