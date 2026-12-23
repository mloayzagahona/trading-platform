package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.*;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AcquisitionRunnerTest {
  static final Instant START = Instant.parse("2026-12-15T18:00:00Z");
  static final Instant END = START.plusSeconds(240);
  static final Instant DEADLINE = END.plusSeconds(3600);
  static final DatasetId ID = new DatasetId("dataset-1");
  static final List<ContractCandidate> CANDIDATES =
      List.of("NQ", "ES", "YM", "GC").stream()
          .map(root ->
              new ContractCandidate(
                  root,
                  "CME",
                  root + "|CME|" + root + "Z6",
                  root + "Z6",
                  LocalDate.parse("2026-12-31"),
                  new BigDecimal("0.25"),
                  List.of(LocalDate.parse("2026-12-15"))))
          .toList();
  @TempDir Path root;
  Fixture fixture;
  final AcquisitionPlan plan = plan("plan-1", "fp-1", START, END);

  @BeforeEach
  void setup() {
    fixture = new Fixture(root);
  }

  @Test
  void completeCollectionStagesAllCandidates() throws IOException {
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state());
    assertEquals(1, fixture.stages);
    assertEquals(result.canonicalDigest(), result.staging().staged().digest());
    assertTrue(Files.isDirectory(root.resolve("artifacts/plan-1/dataset-1")));
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void suspensionDiscardsInFlightProviderPageBeforeArchivingOrStaging() throws IOException {
    var revocations =
        new RevocationCoordinator(
            Clock.fixed(END, ZoneOffset.UTC), (scope, effectiveAt) -> {}, (scope, now) -> {});
    fixture.gate =
        new EntitlementGate(
            scope -> Origin.SYNTHETIC,
            (scope, at) -> {
              throw new AssertionError("synthetic evidence lookup");
            },
            revocations);
    fixture.reply =
        query -> {
          revocations.suspend(
              new AccessScope(
                  AccessScope.Operation.STORE, "governance", "source", "account", ID.value(), null),
              END);
          return page(query, range(0, 4), null);
        };

    var outcome = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.AUTH_BLOCKED, outcome.state());
    assertEquals("DATA_ACCESS_DENIED", outcome.category());
    assertEquals(1, fixture.calls.size());
    assertFalse(Files.exists(root.resolve("raw")));
    assertEquals(0, fixture.stages);
  }

  @Test
  void unresolvedCoverageBlocksCompletionAndStaging() throws IOException {
    fixture.reply = q -> page(q, range(0, q.contractId().startsWith("NQ") ? 3 : 4), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    assertEquals("MD_COVERAGE_UNRESOLVED", result.category());
    assertEquals(0, fixture.stages);
    assertEquals(
        AcquisitionCheckpoint.RangeStatus.FETCHING,
        fixture
            .checkpoints
            .load(plan.planId())
            .orElseThrow()
            .ranges()
            .get(CANDIDATES.getFirst().contractId())
            .status());
    var report = readReport();
    assertEquals("RECONCILED", report.path("status").asText());
    assertEquals(0, report.path("summary").path("unresolvedBars").asInt());
  }

  @Test
  void unresolvedCoverageBlocksCanonicalizationLeavingNoArtifactFile() throws IOException {
    fixture.reply = q -> page(q, range(0, q.contractId().startsWith("NQ") ? 3 : 4), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    assertEquals("MD_COVERAGE_UNRESOLVED", result.category());
    assertFalse(Files.exists(root.resolve("artifacts/plan-1/dataset-1")));
    assertEquals(0, fixture.stages);
  }

  @Test
  void collectWritesDataQualityReportForMatchedLabels() throws IOException {
    fixture.reply = q -> massivePage(q, rangeStarts(0, 4), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state(), result.category() + result.reason());
    assertEquals(1, fixture.stages);
    assertEquals(16, fixture.rowCount());
    var report = readReport();
    assertEquals("RECONCILED", report.path("status").asText());
    assertEquals(16, report.path("summary").path("matchedBars").asInt());
    assertEquals(0, report.path("summary").path("unresolvedBars").asInt());
  }

  @Test
  void labelMismatchIsRecordedAndDoesNotBlock() throws IOException {
    fixture.reply =
        q ->
            q.contractId().startsWith("ES")
                ? massivePage(q, rangeStarts(0, 4), null, LocalDate.parse("2026-12-16"))
                : massivePage(q, rangeStarts(0, 4), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state(), result.category() + result.reason());
    var report = readReport();
    assertEquals(4, report.path("summary").path("mismatchedBars").asInt());
    var discrepancies = report.path("discrepancies");
    assertEquals(1, discrepancies.size());
    var mismatch = discrepancies.get(0);
    assertEquals("VENDOR_LABEL_MISMATCH", mismatch.path("type").asText());
    assertEquals("2026-12-15", mismatch.path("calendarTradingDay").asText());
    assertEquals("2026-12-16", mismatch.path("vendorLabel").asText());
  }

  @Test
  void barOutsideCalendarSessionsBlocksBeforeArtifactAndStage() throws IOException {
    var result = fixture.collect(planWithClosure());
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    assertEquals("MD_LABEL_UNRESOLVED", result.category());
    assertEquals(0, fixture.stages);
    var report = readReport();
    assertEquals("BLOCKED", report.path("status").asText());
    var unresolved = report.path("unresolved");
    assertEquals(4, unresolved.size());
    for (var entry : unresolved) {
      assertEquals("NO_CALENDAR_SESSION", entry.path("reason").asText());
      assertEquals(START.plusSeconds(60).toString(), entry.path("barStart").asText());
    }
    assertFalse(Files.exists(root.resolve("artifacts/plan-1/dataset-1")));
    for (var range : fixture.checkpoints.load(plan.planId()).orElseThrow().ranges().values()) {
      assertNotEquals(AcquisitionCheckpoint.RangeStatus.COMPLETE, range.status());
    }
  }

  @Test
  void reportWriteFailureStopsCollectionAndRetryUsesArchive() throws IOException {
    Files.createFile(root.resolve("quality"));
    assertThrows(IOException.class, () -> fixture.collect(plan));
    assertEquals(0, fixture.stages);
    assertFalse(Files.exists(root.resolve("artifacts/plan-1/dataset-1")));
    assertFalse(Files.exists(root.resolve("quality/plan-1/dataset-1/data-quality.json")));
    for (var range : fixture.checkpoints.load(plan.planId()).orElseThrow().ranges().values()) {
      assertNotEquals(AcquisitionCheckpoint.RangeStatus.COMPLETE, range.status());
    }
    Files.delete(root.resolve("quality"));
    fixture.calls.clear();
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state(), result.category() + result.reason());
    assertEquals(0, fixture.calls.size());
    assertEquals("RECONCILED", readReport().path("status").asText());
  }

  @Test
  void artifactCoversCommonWindowOnlyWhenWarmupIsConfigured() throws IOException {
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(plan).state());
    assertEquals(Duration.ofHours(4), plan.warmup());
    assertTrue(
        fixture.calls.stream().allMatch(q -> q.start().equals(START) && q.end().equals(END)));
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void crashAfterArchiveBeforeCheckpointResumesIdempotently() throws IOException {
    Files.createDirectories(fixture.part());
    assertThrows(IOException.class, () -> fixture.collect(plan));
    assertTrue(fixture.checkpoints.load(plan.planId()).isEmpty());
    assertEquals(1, fixture.rawCount());
    Files.deleteIfExists(fixture.part());
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(plan).state());
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void multiPageResumeKeepsDistinctPageIds() throws IOException {
    fixture.reply =
        q -> {
          int ordinal = q.cursor() == null ? 0 : Integer.parseInt(q.cursor());
          if (ordinal == 2 && fixture.calls.size() == 3) {
            try {
              Files.createDirectory(fixture.part());
            } catch (IOException e) {
              throw new AssertionError(e);
            }
          }
          return page(
              q, range(ordinal, ordinal + 1), ordinal == 3 ? null : String.valueOf(ordinal + 1));
        };
    assertThrows(IOException.class, () -> fixture.collect(plan));
    assertEquals(
        2,
        fixture
            .checkpoints
            .load(plan.planId())
            .orElseThrow()
            .ranges()
            .get(CANDIDATES.getFirst().contractId())
            .nextPageOrdinal());
    Files.deleteIfExists(fixture.part());
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(plan).state());
    assertEquals(16, fixture.rawCount());
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void massiveResultsRestartReplaysArchivedPageAndUsesSavedContinuation() throws IOException {
    String saved = "https://example.test/futures/v1/aggs/NQ?cursor=2";
    fixture.reply =
        q -> {
          if (!q.contractId().startsWith("NQ")) return massivePage(q, rangeStarts(0, 4), null);
          if (q.cursor() == null) return massivePage(q, rangeStarts(0, 2), saved);
          throw new UncheckedIOException(new IOException("interrupted page two"));
        };
    assertThrows(IOException.class, () -> fixture.collect(plan));
    var checkpoint = fixture.checkpoints.load(plan.planId()).orElseThrow();
    var range = checkpoint.ranges().get(CANDIDATES.getFirst().contractId());
    assertEquals(saved, range.cursor());
    assertEquals(1, range.nextPageOrdinal());
    assertEquals(1, fixture.rawCount());

    fixture.calls.clear();
    fixture.reply =
        q -> {
          if (q.contractId().startsWith("NQ")) {
            if (!saved.equals(q.cursor())) throw new AssertionError("expected saved continuation");
            return massivePage(q, rangeStarts(2, 4), null);
          }
          return massivePage(q, rangeStarts(0, 4), null);
        };
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state(), result.category() + result.reason());
    assertEquals(saved, fixture.calls.getFirst().cursor());

    var expected = new TreeSet<String>();
    for (var candidate : CANDIDATES) {
      for (int i = 0; i < 4; i++) {
        expected.add(candidate.contractId() + "@" + START.plusSeconds(i * 60L));
      }
    }
    var stagedKeys = new TreeSet<String>();
    try (var bars =
        CanonicalM1.open(fixture.artifact, AcquisitionRunner.metadata(plan, root, ID))) {
      bars.forEach(bar -> stagedKeys.add(RangeFetchLoop.key(bar)));
    }
    assertEquals(expected, stagedKeys);
  }

  @Test
  void resumeUsesDurablePageWithoutQueryingForCorrections() throws IOException {
    Files.createDirectories(fixture.part());
    assertThrows(IOException.class, () -> fixture.collect(plan));
    Files.deleteIfExists(fixture.part());
    Path object;
    try (var files = Files.list(root.resolve("raw"))) {
      object = files.findFirst().orElseThrow();
    }
    byte[] before = Files.readAllBytes(object);
    fixture.calls.clear();
    fixture.reply =
        q ->
            q.contractId().startsWith("NQ")
                ? page(q, List.of(row(START, "101")), null)
                : page(q, range(0, 4), null);
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(plan).state());
    assertTrue(fixture.calls.stream().noneMatch(q -> q.contractId().startsWith("NQ")));
    assertArrayEquals(before, Files.readAllBytes(object));
    assertEquals(4, fixture.rawCount());
    assertEquals(1, fixture.stages);
  }

  @Test
  void changingCursorWithoutAdvancingRowsDoesNotAdvanceCheckpoint() throws IOException {
    fixture.reply = q -> page(q, range(0, 1), q.cursor() == null ? "A" : "B");
    var outcome = fixture.collect(plan);
    assertEquals("MD_RESPONSE_INVALID", outcome.category());
    assertEquals(2, fixture.calls.size());
    assertEquals(1, fixture.rawCount());
  }

  @Test
  void expiredCursorTriggersBoundedRequeryOfVerifiedRange() throws IOException {
    fixture.reply =
        q -> {
          if (!q.contractId().startsWith("NQ")) return page(q, range(0, 4), null);
          if (q.cursor() == null) return page(q, range(0, 2), "A");
          if (fixture.calls.size() == 2)
            return new RawPage(
                RawPage.Status.CURSOR_EXPIRED,
                new byte[0],
                q.requestIdentity(),
                null,
                null,
                null,
                null);
          return page(q, range(2, 4), null);
        };
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(plan).state());
    assertNull(fixture.calls.get(2).cursor());
    assertEquals("A", fixture.calls.get(3).cursor());
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void repeatedContinuationAbortsBeforeArchivingTheLoopClosingPage() throws IOException {
    fixture.reply =
        q ->
            page(
                q,
                range(fixture.calls.size() - 1, fixture.calls.size()),
                fixture.calls.size() == 2 ? "B" : "A");
    assertEquals("MD_RESPONSE_INVALID", fixture.collect(plan).category());
    assertEquals(3, fixture.calls.size());
    assertEquals(2, fixture.rawCount());
    assertEquals(0, fixture.stages);
  }

  @Test
  void deadlineStopsFetchPreservingCheckpoint() throws IOException {
    fixture.reply =
        q -> {
          fixture.now = DEADLINE;
          return page(q, range(0, 2), "A");
        };
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.DEADLINE, result.state());
    assertEquals("MD_DEADLINE", result.category());
    assertEquals(1, fixture.calls.size());
    assertEquals(6, fixture.checkpoints.load(plan.planId()).orElseThrow().attempts());
  }

  @Test
  void laterInvocationCanResumeWithExplicitNewDeadline() throws IOException {
    fixture.reply =
        q -> {
          fixture.now = DEADLINE;
          return page(q, range(0, 2), "A");
        };
    assertEquals(AcquisitionLifecycle.DEADLINE, fixture.collect(plan).state());
    fixture.reply =
        q -> q.cursor() == null ? page(q, range(0, 4), null) : page(q, range(2, 4), null);
    assertEquals(
        AcquisitionLifecycle.STAGED,
        fixture.runner(DEADLINE.plusSeconds(60)).collect(plan, ID).state());
    assertEquals("A", fixture.calls.get(1).cursor());
    assertEquals(16, fixture.rowCount());
  }

  @Test
  void collectsAndRequiresOnlyDeclaredContractLifetime() throws IOException {
    var midnight = Instant.parse("2026-12-16T00:00:00Z");
    var window = new PlannedRange(midnight.minusSeconds(60), midnight.plusSeconds(60));
    var candidate = CANDIDATES.getFirst();
    var nextDay =
        new ContractCandidate(
            candidate.root(),
            candidate.venue(),
            candidate.contractId(),
            candidate.ticker(),
            candidate.expiry(),
            candidate.tickSize(),
            List.of(LocalDate.parse("2026-12-16")));
    var bounded =
        new AcquisitionPlan(
            "bounded",
            DEADLINE,
            window.startInclusive(),
            window.endExclusive(),
            Duration.ZERO,
            window,
            window,
            List.of(nextDay),
            "schedule-1",
            "a".repeat(64),
            6,
            "fp-bounded",
            "synthetic",
            "acct",
            List.of(
                new OpenSession(
                    LocalDate.parse("2026-12-15"),
                    new PlannedRange(window.startInclusive(), midnight)),
                new OpenSession(
                    LocalDate.parse("2026-12-16"),
                    new PlannedRange(midnight, window.endExclusive()))),
            5,
            "rights-ref-1");
    fixture.reply = q -> page(q, List.of(row(midnight, "100")), null);
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(bounded).state());
    assertEquals(midnight, fixture.calls.getFirst().start());
    assertEquals(1, fixture.rowCount());
  }

  @Test
  void frozenBudgetIncludesFivePlanningCalls() throws IOException {
    var limited =
        new AcquisitionPlan(
            plan.planId(),
            plan.asOf(),
            START,
            END,
            plan.warmup(),
            plan.requestedCoverage(),
            plan.actualCoverage(),
            plan.candidates(),
            plan.scheduleVersion(),
            plan.scheduleHash(),
            6,
            plan.requestFingerprint(),
            plan.source(),
            plan.account(),
            plan.openSessions(),
            plan.planningAttempts(),
            "rights-ref-1");
    assertEquals("MD_BUDGET_DENIED", fixture.collect(limited).category());
    assertEquals(1, fixture.calls.size());
    assertEquals(6, fixture.checkpoints.load(plan.planId()).orElseThrow().attempts());
  }

  @Test
  void crashBeforeFirstCheckpointDoesNotRefundItsAttempt() throws IOException {
    var limited =
        new AcquisitionPlan(
            plan.planId(),
            plan.asOf(),
            START,
            END,
            plan.warmup(),
            plan.requestedCoverage(),
            plan.actualCoverage(),
            plan.candidates(),
            plan.scheduleVersion(),
            plan.scheduleHash(),
            6,
            plan.requestFingerprint(),
            plan.source(),
            plan.account(),
            plan.openSessions(),
            plan.planningAttempts(),
            "rights-ref-1");
    Files.createDirectories(fixture.part());
    assertThrows(IOException.class, () -> fixture.collect(limited));
    Files.deleteIfExists(fixture.part());
    assertEquals("MD_BUDGET_DENIED", fixture.collect(limited).category());
    assertEquals(1, fixture.calls.size());
  }

  @Test
  void explicitlyFrozenClosureDoesNotRequireABar() throws IOException {
    var withClosure = planWithClosure();
    fixture.reply =
        q ->
            page(
                q,
                List.of(
                    row(START, "100"),
                    row(START.plusSeconds(120), "100"),
                    row(START.plusSeconds(180), "100")),
                null);
    assertEquals(AcquisitionLifecycle.STAGED, fixture.collect(withClosure).state());
    assertEquals(12, fixture.rowCount());
  }

  @Test
  void observedBarDuringClosureBlocksStaging() throws IOException {
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, fixture.collect(planWithClosure()).state());
    assertEquals(0, fixture.stages);
  }

  @Test
  void offSessionObservationInOvernightGapBlocksStagingBeforeArtifactWrite() throws IOException {
    Instant dayTwoOpen = START.plusSeconds(240);
    Instant windowEnd = START.plusSeconds(360);
    var candidates =
        CANDIDATES.stream()
            .map(c ->
                new ContractCandidate(
                    c.root(),
                    c.venue(),
                    c.contractId(),
                    c.ticker(),
                    c.expiry(),
                    c.tickSize(),
                    List.of(LocalDate.parse("2026-12-15"), LocalDate.parse("2026-12-16"))))
            .toList();
    var multiDay =
        new AcquisitionPlan(
            "plan-multiday",
            DEADLINE,
            START,
            windowEnd,
            Duration.ZERO,
            new PlannedRange(START, windowEnd),
            new PlannedRange(START, windowEnd),
            candidates,
            "schedule-1",
            "a".repeat(64),
            30,
            "fp-multiday",
            "synthetic",
            "acct",
            List.of(
                new OpenSession(
                    LocalDate.parse("2026-12-15"), new PlannedRange(START, START.plusSeconds(120))),
                new OpenSession(
                    LocalDate.parse("2026-12-16"), new PlannedRange(dayTwoOpen, windowEnd))),
            5,
            "rights-ref-1");
    fixture.reply =
        q ->
            page(
                q,
                List.of(
                    row(START, "100"),
                    row(START.plusSeconds(60), "100"),
                    row(START.plusSeconds(180), "100"),
                    row(dayTwoOpen, "100"),
                    row(dayTwoOpen.plusSeconds(60), "100")),
                null);

    var result = fixture.collect(multiDay);

    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    assertEquals("MD_LABEL_UNRESOLVED", result.category());
    assertEquals(0, fixture.stages);
    assertFalse(Files.exists(root.resolve("artifacts/plan-multiday")));
  }

  private AcquisitionPlan planWithClosure() {
    return new AcquisitionPlan(
        plan.planId(),
        plan.asOf(),
        START,
        END,
        plan.warmup(),
        plan.requestedCoverage(),
        plan.actualCoverage(),
        plan.candidates(),
        plan.scheduleVersion(),
        plan.scheduleHash(),
        plan.attemptBudget(),
        plan.requestFingerprint(),
        plan.source(),
        plan.account(),
        List.of(
            new OpenSession(
                LocalDate.parse("2026-12-15"), new PlannedRange(START, START.plusSeconds(60))),
            new OpenSession(
                LocalDate.parse("2026-12-15"), new PlannedRange(START.plusSeconds(120), END))),
        plan.planningAttempts(),
        "rights-ref-1");
  }

  @Test
  void entitlementRecheckDeniesResumeBeforeAnyFetch() throws IOException {
    fixture.gate =
        (scope, now) -> {
          assertEquals(ID.value(), scope.datasetId());
          assertNull(scope.plannedRange());
          throw new DataAccessDeniedException(DataAccessDeniedException.Reason.UNCOVERED_SCOPE);
        };
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.AUTH_BLOCKED, result.state());
    assertEquals("DATA_ACCESS_DENIED", result.category());
    assertTrue(fixture.calls.isEmpty());
  }

  @Test
  void planIdentityMismatchOnResumeRejectsWithoutFetch() throws IOException {
    fixture.checkpoints.save(
        new AcquisitionCheckpoint.Checkpoint(
            plan.planId(),
            "different",
            plan.actualCoverage(),
            CANDIDATES.stream().map(ContractCandidate::contractId).toList(),
            Map.of(),
            0,
            DEADLINE,
            AcquisitionCheckpoint.RetryState.NONE));
    assertEquals("MD_PLAN_INVALID", fixture.collect(plan).category());
    assertTrue(fixture.calls.isEmpty());
  }

  @Test
  void conflictingDuplicateKeyBlocksCompletion() throws IOException {
    fixture.reply = q -> page(q, List.of(row(START, "100"), row(START, "101")), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    assertEquals("MD_RESPONSE_INVALID", result.category());
    assertEquals(0, fixture.stages);
  }

  @Test
  void stagerOutcomesPassThroughWithoutPublication() throws IOException {
    for (var status : StagingResult.Status.values()) {
      if (status == StagingResult.Status.STAGED) continue;
      fixture.staging =
          status == StagingResult.Status.RETRYABLE
              ? StagingResult.retryable("interrupted before commit")
              : new StagingResult(status, null, "DB_UNREACHABLE", "not staged");
      var result = fixture.collect(plan);
      assertEquals(AcquisitionLifecycle.FAILED, result.state());
      assertSame(fixture.staging, result.staging());
      assertEquals("DB_UNREACHABLE", result.category());
    }
    assertEquals(4, fixture.stages);
    assertEquals(4, fixture.calls.size());
  }

  @Test
  void rejectsPageForDifferentRequestBeforeArchiving() throws IOException {
    fixture.reply =
        q -> {
          RawPage good = page(q, range(0, 4), null);
          return new RawPage(
              RawPage.Status.OK,
              good.body(),
              "wrong-request",
              good.ticker(),
              good.returnedStart(),
              good.returnedEnd(),
              good.continuation());
        };
    assertEquals("MD_RESPONSE_INVALID", fixture.collect(plan).category());
    assertEquals(0, fixture.stages);
    assertFalse(Files.exists(root.resolve("raw")));
  }

  @Test
  void sentinelSafeDiagnostics() throws IOException {
    fixture.reply =
        q -> {
          throw new AcquisitionException(
              Category.MD_RESPONSE_INVALID, "secret-key https://secret@example.test 999999.25");
        };
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.FAILED, result.state());
    assertFalse(result.reason().contains("secret"));
    assertFalse(result.reason().contains("999999.25"));
    assertFalse(Files.exists(root.resolve("raw-meta")));
    assertFalse(Files.exists(root.resolve("checkpoints")));
  }

  @Test
  void budgetExhaustionWithDurableCheckpointIsDeadline() throws IOException {
    fixture.reply = q -> page(q, range(0, 1), "A");
    var limited = plan("plan-1", "fp-1", START, END, 6);
    var result = fixture.collect(limited);
    assertEquals(AcquisitionLifecycle.DEADLINE, result.state());
    assertEquals("MD_BUDGET_DENIED", result.category());
    assertTrue(fixture.checkpoints.load(plan.planId()).isPresent());
  }

  @Test
  void budgetExhaustionWithoutDurableCheckpointIsFailed() throws IOException {
    var limited = plan("plan-1", "fp-1", START, END, 5);
    var result = fixture.collect(limited);
    assertEquals(AcquisitionLifecycle.FAILED, result.state());
    assertEquals("MD_BUDGET_DENIED", result.category());
    assertTrue(fixture.checkpoints.load(plan.planId()).isEmpty());
    assertTrue(fixture.calls.isEmpty());
  }

  @Test
  void archivedPageIsAdoptedBeforeBudgetDenialOnResume() throws IOException {
    var single = plan("plan-1", "fp-1", START, END, 6);
    var bounded =
        new AcquisitionPlan(
            single.planId(),
            single.asOf(),
            single.windowStart(),
            single.windowEnd(),
            single.warmup(),
            single.requestedCoverage(),
            single.actualCoverage(),
            List.of(single.candidates().getFirst()),
            single.scheduleVersion(),
            single.scheduleHash(),
            6,
            single.requestFingerprint(),
            single.source(),
            single.account(),
            single.openSessions(),
            single.planningAttempts(),
            "rights-ref-1");
    fixture.reply = q -> page(q, range(0, 4), null);
    Files.createDirectories(fixture.part());
    assertThrows(IOException.class, () -> fixture.collect(bounded));
    Files.deleteIfExists(fixture.part());
    fixture.calls.clear();
    var resumed = fixture.collect(bounded);
    assertEquals(AcquisitionLifecycle.STAGED, resumed.state());
    assertEquals(0, fixture.calls.size());
    assertEquals(4, fixture.rowCount());
  }

  @Test
  void conflictingLaterPageDoesNotAdvanceCheckpointOrArchive() throws IOException {
    fixture.reply =
        q ->
            q.cursor() == null
                ? page(q, range(0, 1), "A")
                : page(q, List.of(row(START, "101"), row(START, "100")), null);
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, result.state());
    var checkpoint = fixture.checkpoints.load(plan.planId()).orElseThrow();
    var range = checkpoint.ranges().values().iterator().next();
    assertEquals(1, range.nextPageOrdinal());
    assertEquals("A", range.cursor());
    assertEquals(1, fixture.rawCount());
  }

  @Test
  void requeryWithNewContinuationTokenStagesOnce() throws IOException {
    fixture.reply =
        q -> {
          if (!q.contractId().startsWith("NQ")) return page(q, range(0, 4), null);
          if (q.cursor() == null) {
            return fixture.calls.size() == 1
                ? page(q, range(0, 2), "A")
                : page(q, range(0, 2), "B");
          }
          if ("A".equals(q.cursor()))
            return new RawPage(
                RawPage.Status.CURSOR_EXPIRED,
                new byte[0],
                q.requestIdentity(),
                null,
                null,
                null,
                null);
          return page(q, range(2, 4), null);
        };
    var result = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, result.state(), result.category() + result.reason());
    assertEquals(16, fixture.rowCount());
    assertEquals(1, fixture.stages);
  }

  @Test
  void openMinuteNeedsAffirmativeNoTradeEvidence() throws IOException {
    fixture.reply =
        q -> page(q, List.of(row(START, "100"), row(START.plusSeconds(180), "100")), null);
    var missing = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, missing.state());
    assertEquals("MD_COVERAGE_UNRESOLVED", missing.category());
    String evidence =
        String.join(
            ",",
            CANDIDATES.stream()
                .map(c ->
                    "{\"contractId\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"reason\":\"requery\"}"
                        .formatted(c.contractId(), START.plusSeconds(60), START.plusSeconds(180)))
                .toList());
    Files.writeString(root.resolve("no-trade-evidence.json"), "[" + evidence + "]");
    var staged = fixture.collect(plan);
    assertEquals(AcquisitionLifecycle.STAGED, staged.state(), staged.category() + staged.reason());
  }

  static AcquisitionPlan plan(String id, String fp, Instant start, Instant end) {
    return plan(id, fp, start, end, 30);
  }

  static AcquisitionPlan plan(String id, String fp, Instant start, Instant end, int attemptBudget) {
    var interval = new PlannedRange(start, end);
    return new AcquisitionPlan(
        id,
        DEADLINE,
        start,
        end,
        Duration.ofHours(4),
        interval,
        interval,
        CANDIDATES,
        "schedule-1",
        "a".repeat(64),
        attemptBudget,
        fp,
        "synthetic",
        "acct",
        List.of(new OpenSession(LocalDate.parse("2026-12-15"), interval)),
        5,
        "rights-ref-1");
  }

  static List<String> range(int start, int end) {
    return IntStream.range(start, end)
        .mapToObj(i -> row(START.plusSeconds(i * 60L), "100"))
        .toList();
  }

  static String row(Instant start, String price) {
    return """
    {"t":%d,"o":"%s","h":"%s","l":"%s","c":"%s","v":1,"dv":"100","n":null,"bc":1}
    """
        .formatted(start.getEpochSecond() * 1_000_000_000L, price, price, price, price);
  }

  static RawPage page(
      HistoricalMarketDataProvider.MinuteQuery query, List<String> rows, String cursor) {
    String ticker = query.ticker();
    String body =
        """
        {"ticker":"%s","start":"%s","end":"%s","cursor":%s,"rows":[%s]}
        """
            .formatted(
                ticker,
                query.start(),
                query.end(),
                cursor == null ? "null" : '"' + cursor + '"',
                rows.stream().collect(Collectors.joining(",")));
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        ticker,
        query.start(),
        query.end(),
        cursor);
  }

  static List<Instant> rangeStarts(int start, int end) {
    return IntStream.range(start, end).mapToObj(i -> START.plusSeconds(i * 60L)).toList();
  }

  static RawPage massivePage(
      HistoricalMarketDataProvider.MinuteQuery query, List<Instant> starts, String nextUrl) {
    return massivePage(query, starts, nextUrl, LocalDate.parse("2026-12-15"));
  }

  static RawPage massivePage(
      HistoricalMarketDataProvider.MinuteQuery query,
      List<Instant> starts,
      String nextUrl,
      LocalDate label) {
    String results =
        starts.stream()
            .map(start ->
                """
                {"ticker":"%s","window_start":%d,"session_end_date":"%s",
                 "open":"100","high":"100","low":"100","close":"100","volume":1,
                 "transactions":null,"dollar_volume":null}
                """
                    .formatted(query.ticker(), nanos(start), label))
            .collect(Collectors.joining(","));
    String body =
        """
        {"request_id":"req","status":"OK","results":[%s],"next_url":%s}
        """
            .formatted(results, nextUrl == null ? "null" : '"' + nextUrl + '"');
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        query.ticker(),
        query.start(),
        query.end(),
        nextUrl);
  }

  private JsonNode readReport() throws IOException {
    Path report = root.resolve("quality/plan-1/dataset-1/data-quality.json");
    assertTrue(Files.isRegularFile(report), () -> "missing data-quality report: " + report);
    return JsonMapper.builder().build().readTree(Files.readAllBytes(report));
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }

  static final class Fixture implements HistoricalMarketDataProvider, DatasetStager {
    final Path root;
    final AcquisitionCheckpoint checkpoints;
    final List<MinuteQuery> calls = new ArrayList<>();
    Instant now = END;
    DataAccessGate gate = (scope, at) -> {};
    Function<MinuteQuery, RawPage> reply = q -> page(q, range(0, 4), null);
    StagingResult staging;
    int stages;
    Path artifact;

    Fixture(Path root) {
      this.root = root;
      checkpoints = new AcquisitionCheckpoint(root);
    }

    AcquisitionRunner runner() {
      return runner(DEADLINE);
    }

    AcquisitionRunner runner(Instant deadline) {
      return runner(deadline, null);
    }

    AcquisitionRunner runner(Instant deadline, Path gapFillSnapshotDirectory) {
      return new AcquisitionRunner(
          gate,
          this,
          new RawPageArchive(root),
          checkpoints,
          metadata -> this,
          root,
          deadline,
          new Clock() {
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
              throw new UnsupportedOperationException();
            }
          },
          gapFillSnapshotDirectory);
    }

    CollectionOutcome collect(AcquisitionPlan plan) throws IOException {
      return runner().collect(plan, ID);
    }

    Path part() {
      return root.resolve("checkpoints/plan-1.json.part");
    }

    long rawCount() throws IOException {
      try (var paths = Files.list(root.resolve("raw"))) {
        return paths.count();
      }
    }

    int rowCount() throws IOException {
      int rows = 0;
      for (var file : manifest().path("files")) rows += file.path("rows").asInt();
      return rows;
    }

    private tools.jackson.databind.JsonNode manifest() throws IOException {
      return JsonMapper.builder()
          .build()
          .readTree(Files.readAllBytes(artifact.resolve("manifest.json")));
    }

    @Override
    public RawPage discover(DiscoveryQuery q) {
      throw new AssertionError();
    }

    @Override
    public RawPage schedules(ScheduleQuery q) {
      throw new AssertionError();
    }

    @Override
    public RawPage fetch(MinuteQuery q) {
      calls.add(q);
      return reply.apply(q);
    }

    @Override
    public StagingResult reconcile(DatasetId id, Path path) {
      throw new AssertionError();
    }

    @Override
    public StagingResult stage(DatasetId id, Path path) {
      stages++;
      artifact = path;
      if (staging != null) return staging;
      try {
        int rows = rowCount();
        return StagingResult.staged(
            new StagedDataset(
                id,
                manifest().path("logicalDigest").asText(),
                new CoverageAssessment(rows, rows, 0, 0, 0, 0L)));
      } catch (IOException e) {
        throw new AssertionError(e);
      }
    }
  }
}
