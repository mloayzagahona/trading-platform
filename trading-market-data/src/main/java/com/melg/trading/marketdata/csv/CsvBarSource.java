package com.melg.trading.marketdata.csv;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * A {@link BarSource} backed by a strict one-minute CSV file. It emits every validated base bar in
 * chronological order, including rows that fall before the run range and serve only to warm up a
 * forming aggregate; range gating is the responsibility of the aggregation stage. The first invalid
 * row fails the run with the single structured diagnostic from {@link CsvBarReader}.
 */
public final class CsvBarSource implements BarSource {
  private final Path file;
  private final String contractId;
  private final BigDecimal tickSize;

  public CsvBarSource(Path file, String contractId, BigDecimal tickSize) {
    this.file = Objects.requireNonNull(file, "file");
    this.contractId = Objects.requireNonNull(contractId, "contractId");
    this.tickSize = Objects.requireNonNull(tickSize, "tickSize");
    if (contractId.isBlank()) {
      throw new IllegalArgumentException("contractId must not be blank");
    }
    if (tickSize.signum() <= 0) {
      throw new IllegalArgumentException("tickSize must be positive: " + tickSize);
    }
  }

  @Override
  public Stream<CandleBar> open() {
    return CsvBarReader.readAll(file, tickSize).stream().map(this::toBar);
  }

  private CandleBar toBar(CsvBarRow row) {
    return new CandleBar(
        contractId,
        Timeframe.MINUTE_1,
        row.barEndUtc().minusSeconds(60),
        row.barEndUtc(),
        row.barEndUtc(),
        row.sourceSequence(),
        row.open(),
        row.high(),
        row.low(),
        row.close(),
        row.volume(),
        false);
  }
}
