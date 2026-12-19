package com.melg.trading.core.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/** Immutable snapshot bar with exact OHLCV, labels, quality/coverage, and strict eligibility. */
public record SnapshotBar(
    BucketBar bar,
    LocalDate tradingDate,
    LocalDate weekMonday,
    CoverageAssessment coverage,
    Quality quality,
    StrictEligibility eligibility) {
  public SnapshotBar {
    Objects.requireNonNull(bar, "bar");
    Objects.requireNonNull(tradingDate, "tradingDate");
    Objects.requireNonNull(weekMonday, "weekMonday");
    Objects.requireNonNull(coverage, "coverage");
    Objects.requireNonNull(quality, "quality");
    Objects.requireNonNull(eligibility, "eligibility");
  }

  public Instant availability() {
    return bar.actualEnd();
  }

  public BucketMapping.Key key() {
    return bar.key();
  }

  public String contractId() {
    return bar.key().contractId();
  }

  public MarketFrame frame() {
    return bar.key().frame();
  }

  public Instant start() {
    return bar.key().start();
  }

  public BigDecimal open() {
    return bar.open();
  }

  public BigDecimal high() {
    return bar.high();
  }

  public BigDecimal low() {
    return bar.low();
  }

  public BigDecimal close() {
    return bar.close();
  }

  public long volume() {
    return bar.volume();
  }

  public BigDecimal dollarVolume() {
    return bar.dollarVolume();
  }

  public Long tradeCount() {
    return bar.tradeCount();
  }
}
