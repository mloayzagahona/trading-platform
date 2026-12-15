package com.melg.trading.marketdata.calendar;

import java.time.Instant;
import java.util.Objects;

/** An explicit trading interval carrying absolute UTC bounds; offsets are applied at parse time. */
public record TradingInterval(Instant open, Instant close) {
  public TradingInterval {
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(close, "close");
    if (!open.isBefore(close)) {
      throw new IllegalArgumentException(
          "Trading interval must open before it closes: open=" + open + ", close=" + close);
    }
    if (open.getEpochSecond() % 60 != 0 || close.getEpochSecond() % 60 != 0) {
      throw new IllegalArgumentException(
          "Trading interval bounds must be minute-aligned: open=" + open + ", close=" + close);
    }
  }
}
