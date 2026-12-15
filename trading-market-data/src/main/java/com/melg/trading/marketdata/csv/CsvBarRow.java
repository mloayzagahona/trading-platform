package com.melg.trading.marketdata.csv;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One validated one-minute CSV row. {@code barEndUtc} labels the end of the bar (the {@code
 * BAR_END_UTC} convention); {@code sourceSequence} is the 1-based index of the data row within the
 * file and is carried through as bar provenance.
 */
public record CsvBarRow(
    Instant barEndUtc,
    BigDecimal open,
    BigDecimal high,
    BigDecimal low,
    BigDecimal close,
    long volume,
    long sourceSequence) {
  public CsvBarRow {
    Objects.requireNonNull(barEndUtc, "barEndUtc");
    Objects.requireNonNull(open, "open");
    Objects.requireNonNull(high, "high");
    Objects.requireNonNull(low, "low");
    Objects.requireNonNull(close, "close");
    if (sourceSequence < 1) {
      throw new IllegalArgumentException("sourceSequence must be at least 1: " + sourceSequence);
    }
  }
}
