package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.MarketFrame;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ColdBenchmarkResult(
    Kind kind,
    Status status,
    Duration elapsed,
    int attempts,
    boolean rateCompliant,
    boolean priorCacheUsed,
    List<Coverage> coverage,
    String committedDatasetId,
    String checkpointDisposition,
    Failure failure) {
  public ColdBenchmarkResult {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(elapsed, "elapsed");
    Objects.requireNonNull(failure, "failure");
    if (attempts < 0 || elapsed.isNegative() || status != statusOf(failure)) {
      throw new IllegalArgumentException("invalid cold benchmark result");
    }
    coverage = List.copyOf(coverage);
  }

  public enum Kind {
    SYNTHETIC,
    LICENSED
  }

  public enum Status {
    PASSED,
    FAILED
  }

  public enum Failure {
    NONE,
    TIME_TARGET_MISSED,
    COVERAGE_INVALID,
    RATE_VIOLATION,
    PRIOR_CACHE_USED,
    COMMIT_UNCONFIRMED,
    PIPELINE_FAILED
  }

  public record Coverage(
      String product,
      MarketFrame frame,
      Instant startInclusive,
      Instant endExclusive,
      boolean strict) {
    public Coverage {
      Objects.requireNonNull(product, "product");
      Objects.requireNonNull(frame, "frame");
      Objects.requireNonNull(startInclusive, "startInclusive");
      Objects.requireNonNull(endExclusive, "endExclusive");
    }
  }

  public boolean licensedAccepted() {
    return kind == Kind.LICENSED && status == Status.PASSED;
  }

  static Status statusOf(Failure failure) {
    return failure == Failure.NONE ? Status.PASSED : Status.FAILED;
  }
}
