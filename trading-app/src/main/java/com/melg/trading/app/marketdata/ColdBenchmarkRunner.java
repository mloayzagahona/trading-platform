package com.melg.trading.app.marketdata;

import static com.melg.trading.app.marketdata.ColdBenchmarkAcceptance.TARGET;
import static com.melg.trading.app.marketdata.ColdBenchmarkAcceptance.classify;
import static com.melg.trading.app.marketdata.ColdBenchmarkAcceptance.opaqueId;
import static com.melg.trading.app.marketdata.ColdBenchmarkAcceptance.pacingCompliant;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Failure;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Kind;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.governance.LicensedAccessGate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Measures one explicitly authorized discovery-to-publication execution. Elapsed acceptance uses
 * the injected monotonic source; the wall clock supplies the absolute execution deadline.
 */
public final class ColdBenchmarkRunner {
  /** Issued only after licensed authorization succeeds; result construction cannot forge it. */
  public static final class LicensedAcceptance {
    private LicensedAcceptance() {}
  }

  private final Clock clock;
  private final LongSupplier nanoTime;
  private final DataAccessGate accessGate;
  private final LicensedAccessGate licensedGate;
  private final CacheVerifier cacheVerifier;
  private final CommitVerifier commitVerifier;

  @FunctionalInterface
  public interface Execution {
    ExecutionOutcome run(Instant deadline);
  }

  /** Independently checks whether the execution touched prior provider cache data. */
  @FunctionalInterface
  public interface CacheVerifier {
    boolean priorCacheUsed(AccessScope authorization, List<Instant> attemptStarts);
  }

  /** Independently confirms that the dataset is the authoritative published commit. */
  @FunctionalInterface
  public interface CommitVerifier {
    boolean confirmed(AccessScope authorization, DatasetId datasetId);
  }

  public record Request(Kind kind, AccessScope authorization, Execution execution) {
    public Request {
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(authorization, "authorization");
      Objects.requireNonNull(execution, "execution");
    }
  }

  public record ExecutionOutcome(
      List<Instant> attemptStarts,
      List<Coverage> coverage,
      String committedDatasetId,
      String checkpointDisposition) {
    public ExecutionOutcome {
      attemptStarts = List.copyOf(attemptStarts);
      coverage = List.copyOf(coverage);
      committedDatasetId = opaqueId(committedDatasetId);
      checkpointDisposition = opaqueId(checkpointDisposition);
    }
  }

  public ColdBenchmarkRunner(
      Clock clock,
      LongSupplier nanoTime,
      DataAccessGate accessGate,
      LicensedAccessGate licensedGate,
      CacheVerifier cacheVerifier,
      CommitVerifier commitVerifier) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    this.accessGate = Objects.requireNonNull(accessGate, "accessGate");
    this.licensedGate = Objects.requireNonNull(licensedGate, "licensedGate");
    this.cacheVerifier = Objects.requireNonNull(cacheVerifier, "cacheVerifier");
    this.commitVerifier = Objects.requireNonNull(commitVerifier, "commitVerifier");
  }

  public ColdBenchmarkResult run(Request request) {
    Objects.requireNonNull(request, "request");
    LicensedAcceptance acceptance = null;
    if (request.kind() == Kind.LICENSED) {
      licensedGate.requireLicensed(request.authorization(), clock.instant());
      acceptance = new LicensedAcceptance();
    } else {
      accessGate.require(request.authorization(), clock.instant());
    }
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
          failure,
          null);
    }
    Duration elapsed = elapsedSince(start);
    boolean rateCompliant = pacingCompliant(outcome.attemptStarts());
    boolean priorCacheUsed = priorCacheUsed(request.authorization(), outcome.attemptStarts());
    boolean committed = commitConfirmed(request.authorization(), outcome.committedDatasetId());
    Failure failure =
        classify(outcome.coverage(), elapsed, rateCompliant, priorCacheUsed, committed);
    return new ColdBenchmarkResult(
        request.kind(),
        ColdBenchmarkResult.statusOf(failure),
        elapsed,
        outcome.attemptStarts().size(),
        rateCompliant,
        priorCacheUsed,
        outcome.coverage(),
        outcome.committedDatasetId(),
        outcome.checkpointDisposition(),
        failure,
        failure == Failure.NONE ? acceptance : null);
  }

  private Duration elapsedSince(long start) {
    return Duration.ofNanos(nanoTime.getAsLong() - start);
  }

  private boolean priorCacheUsed(AccessScope authorization, List<Instant> attemptStarts) {
    try {
      return cacheVerifier.priorCacheUsed(authorization, attemptStarts);
    } catch (RuntimeException exception) {
      return true;
    }
  }

  private boolean commitConfirmed(AccessScope authorization, String datasetId) {
    if (datasetId == null) {
      return false;
    }
    try {
      return commitVerifier.confirmed(authorization, new DatasetId(datasetId));
    } catch (RuntimeException exception) {
      return false;
    }
  }
}
