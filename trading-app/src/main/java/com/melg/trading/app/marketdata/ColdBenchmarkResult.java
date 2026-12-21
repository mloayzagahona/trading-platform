package com.melg.trading.app.marketdata;

import com.melg.trading.app.marketdata.ColdBenchmarkRunner.LicensedAcceptance;
import com.melg.trading.core.marketdata.MarketFrame;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable cold benchmark outcome; licensed acceptance is derived from verified execution. */
public final class ColdBenchmarkResult {
  private final Kind kind;
  private final Status status;
  private final Duration elapsed;
  private final int attempts;
  private final boolean rateCompliant;
  private final boolean priorCacheUsed;
  private final List<Coverage> coverage;
  private final String committedDatasetId;
  private final String checkpointDisposition;
  private final Failure failure;
  private final LicensedAcceptance licensedAcceptance;

  ColdBenchmarkResult(
      Kind kind,
      Status status,
      Duration elapsed,
      int attempts,
      boolean rateCompliant,
      boolean priorCacheUsed,
      List<Coverage> coverage,
      String committedDatasetId,
      String checkpointDisposition,
      Failure failure,
      LicensedAcceptance licensedAcceptance) {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(elapsed, "elapsed");
    Objects.requireNonNull(failure, "failure");
    if (attempts < 0 || elapsed.isNegative() || status != statusOf(failure)) {
      throw new IllegalArgumentException("invalid cold benchmark result");
    }
    if (licensedAcceptance != null && (kind != Kind.LICENSED || status != Status.PASSED)) {
      throw new IllegalArgumentException("invalid licensed acceptance");
    }
    this.kind = kind;
    this.status = status;
    this.elapsed = elapsed;
    this.attempts = attempts;
    this.rateCompliant = rateCompliant;
    this.priorCacheUsed = priorCacheUsed;
    this.coverage = List.copyOf(coverage);
    this.committedDatasetId = committedDatasetId;
    this.checkpointDisposition = checkpointDisposition;
    this.failure = failure;
    this.licensedAcceptance = licensedAcceptance;
  }

  public Kind kind() {
    return kind;
  }

  public Status status() {
    return status;
  }

  public Duration elapsed() {
    return elapsed;
  }

  public int attempts() {
    return attempts;
  }

  public boolean rateCompliant() {
    return rateCompliant;
  }

  public boolean priorCacheUsed() {
    return priorCacheUsed;
  }

  public List<Coverage> coverage() {
    return coverage;
  }

  public String committedDatasetId() {
    return committedDatasetId;
  }

  public String checkpointDisposition() {
    return checkpointDisposition;
  }

  public Failure failure() {
    return failure;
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
      product = ColdBenchmarkAcceptance.safeProduct(product);
      Objects.requireNonNull(frame, "frame");
      Objects.requireNonNull(startInclusive, "startInclusive");
      Objects.requireNonNull(endExclusive, "endExclusive");
    }
  }

  public boolean licensedAccepted() {
    return licensedAcceptance != null;
  }

  static Status statusOf(Failure failure) {
    return failure == Failure.NONE ? Status.PASSED : Status.FAILED;
  }

  @Override
  public String toString() {
    return "ColdBenchmarkResult[kind="
        + kind
        + ", status="
        + status
        + ", elapsed="
        + elapsed
        + ", attempts="
        + attempts
        + ", failure="
        + failure
        + "]";
  }
}
