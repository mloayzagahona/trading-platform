package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Failure;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Kind;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Status;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.CacheVerifier;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.CommitVerifier;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.ExecutionOutcome;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.Request;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.marketdata.governance.LicensedAccessGate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ColdBenchmarkRunnerTest {
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2026-03-01T00:00:00Z");
  private static final String DATASET = "confirmed-generation";
  private static final AccessScope AUTHORIZATION =
      new AccessScope(Operation.ACQUIRE, "benchmark", "source", "account", DATASET, null);
  private static final List<Coverage> COMPLETE =
      Stream.of("NQ", "ES", "YM", "GC")
          .flatMap(product ->
              Arrays.stream(MarketFrame.values())
                  .map(frame -> new Coverage(product, frame, START, END, true)))
          .toList();
  private static final List<Instant> ATTEMPTS = attemptStarts(9);
  private static final DataAccessGate ALLOW = (scope, now) -> {};
  private static final LicensedAccessGate DENY_LICENSED =
      (scope, now) -> {
        throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
      };
  private static final CacheVerifier NO_CACHE = (scope, starts) -> false;
  private static final CommitVerifier COMMITTED =
      (scope, dataset) -> DATASET.equals(dataset.value());
  private final AtomicLong nanos = new AtomicLong();
  private final ColdBenchmarkRunner runner = runner(NO_CACHE, COMMITTED);

  @Test
  void completeRunAt540SecondsPassesAndSyntheticCannotSatisfyLicensedGate() {
    var result =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> {
                  assertEquals(START.plusSeconds(600), deadline);
                  advance(480);
                  var outcome = outcome(COMPLETE, DATASET);
                  advance(60);
                  return outcome;
                }));
    assertEquals(Status.PASSED, result.status());
    assertEquals(Duration.ofSeconds(540), result.elapsed());
    assertEquals(Failure.NONE, result.failure());
    assertEquals(DATASET, result.committedDatasetId());
    assertEquals(32, result.coverage().size());
    assertTrue(result.rateCompliant());
    assertFalse(result.priorCacheUsed());
    assertFalse(result.licensedAccepted());
  }

  @Test
  void exactly600SecondsFailsAndReportsCheckpoint() {
    var missed =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> {
                  advance(600);
                  return new ExecutionOutcome(ATTEMPTS, List.of(), null, "plan-1-page-7");
                }));
    assertEquals(Status.FAILED, missed.status());
    assertEquals(Duration.ofSeconds(600), missed.elapsed());
    assertEquals(Failure.TIME_TARGET_MISSED, missed.failure());
    assertEquals("plan-1-page-7", missed.checkpointDisposition());
    assertEquals(9, missed.attempts());
  }

  @Test
  void missingFrameOrRateViolationFailsBeforeAcceptance() {
    assertEquals(
        Failure.RATE_VIOLATION,
        run(outcome(List.of(START, START.plusSeconds(14)), COMPLETE, DATASET)).failure());
    assertEquals(
        Failure.RATE_VIOLATION,
        run(outcome(
                List.of(
                    START,
                    START.plusSeconds(15),
                    START.plusSeconds(30),
                    START.plusSeconds(45),
                    START.plusSeconds(59)),
                COMPLETE,
                DATASET))
            .failure());
    var cacheUsed =
        runner(
                (scope, starts) -> {
                  assertEquals(AUTHORIZATION, scope);
                  assertEquals(ATTEMPTS, starts);
                  return true;
                },
                COMMITTED)
            .run(
                new Request(Kind.SYNTHETIC, AUTHORIZATION, deadline -> outcome(COMPLETE, DATASET)));
    assertEquals(Failure.PRIOR_CACHE_USED, cacheUsed.failure());
    assertTrue(cacheUsed.priorCacheUsed());
    assertEquals(
        Failure.PRIOR_CACHE_USED,
        runner(
                (scope, starts) -> {
                  throw new IllegalStateException("cache audit unavailable");
                },
                COMMITTED)
            .run(new Request(Kind.SYNTHETIC, AUTHORIZATION, deadline -> outcome(COMPLETE, DATASET)))
            .failure());
    assertEquals(Failure.COMMIT_UNCONFIRMED, run(outcome(COMPLETE, " ")).failure());
    assertCoverageInvalid(COMPLETE.subList(1, COMPLETE.size()));
    assertCoverageInvalid(COMPLETE.stream().filter(row -> !row.product().equals("GC")).toList());
    var extra = new ArrayList<>(COMPLETE);
    extra.add(new Coverage("RTY", MarketFrame.H4, START, END, true));
    assertCoverageInvalid(extra);
    extra.removeLast();
    extra.set(0, extra.get(1));
    assertCoverageInvalid(extra);
    for (Coverage invalid :
        List.of(
            new Coverage("NQ", MarketFrame.M1, START, END.minusNanos(1), true),
            new Coverage("NQ", MarketFrame.M1, START, END, false),
            new Coverage(
                "NQ",
                MarketFrame.M1,
                END,
                END.atOffset(ZoneOffset.UTC).plusMonths(2).toInstant(),
                true))) {
      var replaced = new ArrayList<>(COMPLETE);
      replaced.set(0, invalid);
      assertCoverageInvalid(replaced);
    }
  }

  @Test
  void fabricatedOrUncommittedDatasetIdIsRejectedByAuthoritativeVerifier() {
    var verifiedIds = new ArrayList<DatasetId>();
    var verifyingRunner =
        runner(
            NO_CACHE,
            (scope, dataset) -> {
              assertEquals(AUTHORIZATION, scope);
              verifiedIds.add(dataset);
              return false;
            });
    var result =
        verifyingRunner.run(
            new Request(Kind.SYNTHETIC, AUTHORIZATION, deadline -> outcome(COMPLETE, DATASET)));
    assertEquals(Failure.COMMIT_UNCONFIRMED, result.failure());
    assertEquals(DATASET, result.committedDatasetId());
    assertEquals(List.of(new DatasetId(DATASET)), verifiedIds);
  }

  @Test
  void wallClockJumpsDoNotSkewMonotonicElapsedBoundary() {
    var wall = new MutableClock(START);
    var mono = new AtomicLong();
    var wallSensitiveRunner =
        new ColdBenchmarkRunner(wall, mono::get, ALLOW, DENY_LICENSED, NO_CACHE, COMMITTED);
    var passed =
        wallSensitiveRunner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> {
                  assertEquals(START.plusSeconds(600), deadline);
                  wall.advance(Duration.ofHours(2));
                  mono.addAndGet(Duration.ofSeconds(540).toNanos());
                  wall.advance(Duration.ofHours(-4));
                  return outcome(COMPLETE, DATASET);
                }));
    assertEquals(Status.PASSED, passed.status());
    assertEquals(Duration.ofSeconds(540), passed.elapsed());
    wall.set(START);
    mono.set(0);
    var missed =
        wallSensitiveRunner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> {
                  wall.advance(Duration.ofHours(-4));
                  mono.addAndGet(Duration.ofSeconds(600).toNanos());
                  return outcome(COMPLETE, DATASET);
                }));
    assertEquals(Failure.TIME_TARGET_MISSED, missed.failure());
    assertEquals(Duration.ofSeconds(600), missed.elapsed());
  }

  @Test
  void outcomeCoverageAndIdentifierSentinelsAreSanitizedBeforeRetention() {
    String sentinel = "credential-sentinel /private/path-sentinel row-value-sentinel";
    var coverage = new ArrayList<>(COMPLETE);
    coverage.set(0, new Coverage(sentinel, MarketFrame.M1, START, END, true));
    var result =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> new ExecutionOutcome(ATTEMPTS, coverage, sentinel, sentinel)));
    assertEquals(Failure.COVERAGE_INVALID, result.failure());
    assertEquals("UNKNOWN", result.coverage().getFirst().product());
    assertNull(result.committedDatasetId());
    assertNull(result.checkpointDisposition());
    assertFalse(result.coverage().toString().contains("sentinel"));
    assertFalse(result.toString().contains("sentinel"));
  }

  @Test
  void pipelineFailureRecordsElapsedWithoutRawCause() {
    var result =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                AUTHORIZATION,
                deadline -> {
                  advance(13);
                  throw new IllegalStateException(
                      "credential-sentinel /private/path-sentinel row-value-sentinel");
                }));
    assertEquals(Failure.PIPELINE_FAILED, result.failure());
    assertEquals(Duration.ofSeconds(13), result.elapsed());
    assertFalse(result.toString().contains("sentinel"));
    assertFalse(result.licensedAccepted());
  }

  @Test
  void unauthorizedBenchmarkIsDeniedBeforeExecution() {
    var calls = new AtomicInteger();
    var denied =
        new ColdBenchmarkRunner(
            Clock.fixed(START, ZoneOffset.UTC),
            nanos::get,
            (scope, now) -> {
              throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN);
            },
            DENY_LICENSED,
            NO_CACHE,
            COMMITTED);
    assertThrows(
        DataAccessDeniedException.class,
        () ->
            denied.run(
                new Request(
                    Kind.SYNTHETIC,
                    AUTHORIZATION,
                    deadline -> {
                      calls.incrementAndGet();
                      return outcome(COMPLETE, DATASET);
                    })));
    assertEquals(0, calls.get());
  }

  @Test
  void benchmarkResultCannotBeForgedThroughPublicConstruction() {
    assertEquals(0, ColdBenchmarkResult.class.getConstructors().length);
    assertEquals(0, ColdBenchmarkRunner.LicensedAcceptance.class.getConstructors().length);
  }

  @Test
  void licensedBenchmarkRequiresSeparateAuthorizationAndOnlyAcceptsVerifiedPasses() {
    var calls = new AtomicInteger();
    assertThrows(
        DataAccessDeniedException.class,
        () ->
            runner.run(
                new Request(
                    Kind.LICENSED,
                    AUTHORIZATION,
                    deadline -> {
                      calls.incrementAndGet();
                      return outcome(COMPLETE, DATASET);
                    })));
    assertEquals(0, calls.get());

    var licensedRunner =
        new ColdBenchmarkRunner(
            Clock.fixed(START, ZoneOffset.UTC),
            nanos::get,
            ALLOW,
            (scope, now) -> {},
            NO_CACHE,
            COMMITTED);
    var passed =
        licensedRunner.run(
            new Request(
                Kind.LICENSED,
                AUTHORIZATION,
                deadline -> {
                  advance(480);
                  return outcome(COMPLETE, DATASET);
                }));
    assertTrue(passed.licensedAccepted());
    var failed =
        licensedRunner.run(
            new Request(
                Kind.LICENSED,
                AUTHORIZATION,
                deadline -> outcome(List.of(START, START.plusSeconds(14)), COMPLETE, DATASET)));
    assertFalse(failed.licensedAccepted());
  }

  private void assertCoverageInvalid(List<Coverage> coverage) {
    assertEquals(Failure.COVERAGE_INVALID, run(outcome(coverage, DATASET)).failure());
  }

  private ColdBenchmarkRunner runner(CacheVerifier cache, CommitVerifier commit) {
    return new ColdBenchmarkRunner(
        Clock.fixed(START, ZoneOffset.UTC), nanos::get, ALLOW, DENY_LICENSED, cache, commit);
  }

  private ColdBenchmarkResult run(ExecutionOutcome outcome) {
    return runner.run(new Request(Kind.SYNTHETIC, AUTHORIZATION, deadline -> outcome));
  }

  private static ExecutionOutcome outcome(List<Coverage> coverage, String dataset) {
    return outcome(ATTEMPTS, coverage, dataset);
  }

  private static ExecutionOutcome outcome(
      List<Instant> attempts, List<Coverage> coverage, String dataset) {
    return new ExecutionOutcome(attempts, coverage, dataset, "checkpoint-recorded");
  }

  private static List<Instant> attemptStarts(int count) {
    return Stream.iterate(START, instant -> instant.plusSeconds(15)).limit(count).toList();
  }

  private void advance(long seconds) {
    nanos.addAndGet(Duration.ofSeconds(seconds).toNanos());
  }

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void set(Instant instant) {
      now = instant;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }
  }
}
