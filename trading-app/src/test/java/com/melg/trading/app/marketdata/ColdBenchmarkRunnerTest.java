package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Failure;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Kind;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Status;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.ExecutionOutcome;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.Request;
import com.melg.trading.core.marketdata.MarketFrame;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ColdBenchmarkRunnerTest {
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2026-03-01T00:00:00Z");
  private static final String DATASET = "confirmed-generation";
  private static final List<Coverage> COMPLETE =
      Stream.of("NQ", "ES", "YM", "GC")
          .flatMap(product ->
              Arrays.stream(MarketFrame.values())
                  .map(frame -> new Coverage(product, frame, START, END, true)))
          .toList();
  private final AtomicLong nanos = new AtomicLong();
  private final ColdBenchmarkRunner runner =
      new ColdBenchmarkRunner(Clock.fixed(START, ZoneOffset.UTC), nanos::get);

  @Test
  void completeRunAt540SecondsPassesAndSyntheticCannotSatisfyLicensedGate() {
    var result =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                deadline -> {
                  assertEquals(START.plusSeconds(600), deadline);
                  advance(480);
                  var outcome = outcome(COMPLETE, true, false, DATASET);
                  advance(60);
                  return outcome;
                }));
    assertEquals(Status.PASSED, result.status());
    assertEquals(Duration.ofSeconds(540), result.elapsed());
    assertEquals(Failure.NONE, result.failure());
    assertEquals(DATASET, result.committedDatasetId());
    assertEquals(32, result.coverage().size());
    assertFalse(result.licensedAccepted());
  }

  @Test
  void exactly600SecondsFailsAndReportsCheckpoint() {
    var missed =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
                deadline -> {
                  advance(600);
                  return new ExecutionOutcome(9, false, false, List.of(), null, "plan-1-page-7");
                }));
    assertEquals(Status.FAILED, missed.status());
    assertEquals(Duration.ofSeconds(600), missed.elapsed());
    assertEquals(Failure.TIME_TARGET_MISSED, missed.failure());
    assertEquals("plan-1-page-7", missed.checkpointDisposition());
    assertEquals(9, missed.attempts());
  }

  @Test
  void missingFrameOrRateViolationFailsBeforeAcceptance() {
    assertEquals(Failure.RATE_VIOLATION, run(outcome(COMPLETE, false, false, DATASET)).failure());
    assertEquals(Failure.PRIOR_CACHE_USED, run(outcome(COMPLETE, true, true, DATASET)).failure());
    assertEquals(Failure.COMMIT_UNCONFIRMED, run(outcome(COMPLETE, true, false, " ")).failure());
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
  void pipelineFailureRecordsElapsedWithoutRawCause() {
    var result =
        runner.run(
            new Request(
                Kind.SYNTHETIC,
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

  private void assertCoverageInvalid(List<Coverage> coverage) {
    assertEquals(Failure.COVERAGE_INVALID, run(outcome(coverage, true, false, DATASET)).failure());
  }

  private ColdBenchmarkResult run(ExecutionOutcome outcome) {
    return runner.run(new Request(Kind.SYNTHETIC, deadline -> outcome));
  }

  private static ExecutionOutcome outcome(
      List<Coverage> coverage, boolean rate, boolean cached, String dataset) {
    return new ExecutionOutcome(9, rate, cached, coverage, dataset, "checkpoint-recorded");
  }

  private void advance(long seconds) {
    nanos.addAndGet(Duration.ofSeconds(seconds).toNanos());
  }
}
