package com.melg.trading.app.marketdata;

import static java.time.ZoneOffset.UTC;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Failure;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Kind;
import com.melg.trading.core.marketdata.MarketFrame;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** Measures one explicitly supplied discovery-to-publication execution. */
public final class ColdBenchmarkRunner {
  private static final Duration TARGET = Duration.ofSeconds(600);
  private static final Set<String> PRODUCTS = Set.of("NQ", "ES", "YM", "GC");
  private static final int EXPECTED_COVERAGE = PRODUCTS.size() * MarketFrame.values().length;
  private static final Pattern OPAQUE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,127}");
  private final Clock clock;
  private final LongSupplier nanoTime;

  @FunctionalInterface
  public interface Execution {
    ExecutionOutcome run(Instant deadline);
  }

  public record Request(Kind kind, Execution execution) {
    public Request {
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(execution, "execution");
    }
  }

  public record ExecutionOutcome(
      int attempts,
      boolean rateCompliant,
      boolean priorCacheUsed,
      List<Coverage> coverage,
      String committedDatasetId,
      String checkpointDisposition) {
    public ExecutionOutcome {
      if (attempts < 0) {
        throw new IllegalArgumentException("attempts must be nonnegative");
      }
      coverage = List.copyOf(coverage);
      committedDatasetId = opaqueId(committedDatasetId);
      checkpointDisposition = opaqueId(checkpointDisposition);
    }
  }

  public ColdBenchmarkRunner() {
    this(Clock.systemUTC(), System::nanoTime);
  }

  public ColdBenchmarkRunner(Clock clock, LongSupplier nanoTime) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
  }

  public ColdBenchmarkResult run(Request request) {
    Instant deadline = clock.instant().plus(TARGET);
    ExecutionOutcome outcome;
    long start = nanoTime.getAsLong();
    try {
      outcome = Objects.requireNonNull(request.execution().run(deadline));
    } catch (RuntimeException exception) {
      Failure failure = Failure.PIPELINE_FAILED;
      return new ColdBenchmarkResult(
          request.kind(),
          ColdBenchmarkResult.statusOf(failure),
          elapsedSince(start),
          0,
          false,
          false,
          List.of(),
          null,
          null,
          failure);
    }
    Duration elapsed = elapsedSince(start);
    Failure failure = classify(outcome, elapsed);
    return new ColdBenchmarkResult(
        request.kind(),
        ColdBenchmarkResult.statusOf(failure),
        elapsed,
        outcome.attempts(),
        outcome.rateCompliant(),
        outcome.priorCacheUsed(),
        outcome.coverage(),
        outcome.committedDatasetId(),
        outcome.checkpointDisposition(),
        failure);
  }

  private Duration elapsedSince(long start) {
    return Duration.ofNanos(nanoTime.getAsLong() - start);
  }

  private static Failure classify(ExecutionOutcome outcome, Duration elapsed) {
    if (elapsed.compareTo(TARGET) >= 0) return Failure.TIME_TARGET_MISSED;
    if (!outcome.rateCompliant()) return Failure.RATE_VIOLATION;
    if (outcome.priorCacheUsed()) return Failure.PRIOR_CACHE_USED;
    if (!validCoverage(outcome.coverage())) return Failure.COVERAGE_INVALID;
    return outcome.committedDatasetId() == null ? Failure.COMMIT_UNCONFIRMED : Failure.NONE;
  }

  private static boolean validCoverage(List<Coverage> coverage) {
    if (coverage.size() != EXPECTED_COVERAGE) return false;
    var frames = new HashMap<String, EnumSet<MarketFrame>>();
    Instant start = Instant.MIN;
    Instant end = Instant.MAX;
    for (Coverage entry : coverage) {
      if (!entry.strict()
          || !PRODUCTS.contains(entry.product())
          || !frames
              .computeIfAbsent(entry.product(), unused -> EnumSet.noneOf(MarketFrame.class))
              .add(entry.frame())) {
        return false;
      }
      if (entry.startInclusive().isAfter(start)) start = entry.startInclusive();
      if (entry.endExclusive().isBefore(end)) end = entry.endExclusive();
    }
    try {
      return !end.isBefore(start.atOffset(UTC).plusMonths(2).toInstant());
    } catch (DateTimeException exception) {
      return false;
    }
  }

  private static String opaqueId(String value) {
    return value != null && OPAQUE_ID.matcher(value).matches() ? value : null;
  }
}
