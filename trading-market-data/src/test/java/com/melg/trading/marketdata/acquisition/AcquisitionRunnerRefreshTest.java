package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.*;
import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AcquisitionRunnerRefreshTest {
  private static final DatasetId NEW_ID = new DatasetId("dataset-2");
  private static final Duration OVERLAP = Duration.ofMinutes(2);
  @TempDir Path root;
  private Fixture fixture;
  private final com.melg.trading.core.marketdata.AcquisitionPlan previous =
      plan("plan-1", "fp-1", START, END);
  private String previousDigest;

  @BeforeEach
  void stagePrevious() throws IOException {
    fixture = new Fixture(root);
    var result = fixture.collect(previous);
    assertEquals(AcquisitionLifecycle.STAGED, result.state());
    previousDigest = result.canonicalDigest();
    fixture.calls.clear();
    fixture.stages = 0;
  }

  @Test
  void identicalOverlapReusesWithoutDuplicateBars() throws IOException {
    fixture.reply = q -> page(q, range(0, 2), null);
    var result = refresh();
    assertEquals(AcquisitionLifecycle.STAGED, result.state());
    assertEquals(previousDigest, result.canonicalDigest());
    assertEquals(NEW_ID, result.datasetId());
    assertEquals(1, fixture.stages);
    assertEquals(16, fixture.rowCount());
    assertEquals(4, fixture.calls.size());
    assertTrue(
        fixture.calls.stream()
            .allMatch(q -> q.start().equals(START) && q.end().equals(START.plus(OVERLAP))));
  }

  @Test
  void changedOverlapEndsPendingReviewAndStagesNothing() throws IOException {
    changedOverlap();
    assertEquals(AcquisitionLifecycle.PENDING_REVIEW, refresh().state());
    assertEquals(0, fixture.stages);
    var evidence =
        RevisionEvidence.read(root, RevisionEvidence.refreshId(previous, NEW_ID)).orElseThrow();
    assertEquals(RevisionEvidence.ApprovalStatus.PENDING_REVIEW, evidence.approvalStatus());
    assertNull(evidence.reviewer());
    assertEquals(previousDigest, evidence.previousLogicalDigest());
    assertEquals(ID.value(), evidence.previousDatasetId());
    assertEquals(NEW_ID.value(), evidence.newDatasetId());
    assertEquals(4, evidence.changedKeyCount());
    assertEquals(
        AcquisitionLifecycle.PENDING_REVIEW, fixture.runner().collect(previous, NEW_ID).state());
    assertEquals(4, fixture.calls.size());
  }

  @Test
  void approvedRevisionStagesWithoutRefetch() throws IOException {
    changedOverlap();
    assertEquals(AcquisitionLifecycle.PENDING_REVIEW, refresh().state());
    String id = RevisionEvidence.refreshId(previous, NEW_ID);
    assertThrows(
        IllegalArgumentException.class, () -> fixture.runner().approveRefresh(id, " ", true));
    assertTrue(fixture.runner().approveRefresh(id, "reviewer-1", true));
    assertFalse(fixture.runner().approveRefresh(id, "reviewer-2", false));
    var approved = RevisionEvidence.read(root, id).orElseThrow();
    assertEquals(RevisionEvidence.ApprovalStatus.APPROVED, approved.approvalStatus());
    assertEquals("reviewer-1", approved.reviewer());
    assertEquals(fixture.now, approved.decidedAt());
    var result = fixture.runner().collect(previous, NEW_ID);
    assertEquals(AcquisitionLifecycle.STAGED, result.state());
    assertEquals(approved.newLogicalDigest(), result.canonicalDigest());
    assertNotEquals(previousDigest, result.canonicalDigest());
    assertEquals(1, fixture.stages);
    assertEquals(4, fixture.calls.size());
  }

  @Test
  void rejectedRevisionCannotStageViaRefreshOrCollect() throws IOException {
    changedOverlap();
    assertEquals(AcquisitionLifecycle.PENDING_REVIEW, refresh().state());
    String id = RevisionEvidence.refreshId(previous, NEW_ID);
    assertTrue(fixture.runner().approveRefresh(id, "reviewer-1", false));
    assertEquals(
        RevisionEvidence.ApprovalStatus.REJECTED,
        RevisionEvidence.read(root, id).orElseThrow().approvalStatus());
    assertEquals(AcquisitionLifecycle.FAILED, refresh().state());
    assertEquals(AcquisitionLifecycle.FAILED, fixture.runner().collect(previous, NEW_ID).state());
    assertEquals(0, fixture.stages);
    assertEquals(4, fixture.calls.size());
  }

  @Test
  void refetchesOnlyOverlapAndUncoveredTail() throws IOException {
    var next = plan("plan-2", "fp-2", START.plusSeconds(60), END.plusSeconds(60));
    fixture.reply =
        q -> q.start().equals(END) ? page(q, range(4, 5), null) : page(q, range(1, 2), null);
    assertEquals(
        AcquisitionLifecycle.STAGED,
        fixture.runner().refresh(previous, next, NEW_ID, Duration.ofMinutes(1)).state());
    assertEquals(16, fixture.rowCount());
    assertEquals(8, fixture.calls.size());
    assertTrue(
        fixture.calls.stream()
            .allMatch(q -> q.start().equals(END) || q.start().equals(next.windowStart())));
  }

  @Test
  void tamperedPriorArchiveBlocksRefreshBeforeAnyFetch() throws IOException {
    try (var files = Files.list(root.resolve("raw"))) {
      Files.writeString(files.findFirst().orElseThrow(), "{}");
    }
    var result = refresh();
    assertEquals("MD_ARCHIVE_INVALID", result.category());
    assertEquals(0, fixture.stages);
    assertTrue(fixture.calls.isEmpty());
  }

  @Test
  void deniedPreviousScopeLeavesNoIntentOrRevision() throws IOException {
    fixture.reply = q -> page(q, range(0, 2), null);
    fixture.gate =
        (scope, at) -> {
          if (ID.value().equals(scope.datasetId())) {
            throw new DataAccessDeniedException(DataAccessDeniedException.Reason.UNCOVERED_SCOPE);
          }
        };
    var denied = fixture.runner().refresh(previous, previous, NEW_ID, OVERLAP);
    assertEquals(AcquisitionLifecycle.AUTH_BLOCKED, denied.state());
    assertFalse(Files.exists(root.resolve("revisions")));
    assertTrue(RevisionEvidence.read(root, RevisionEvidence.refreshId(previous, NEW_ID)).isEmpty());
    fixture.gate = (scope, at) -> {};
    assertEquals(AcquisitionLifecycle.STAGED, refresh().state());
  }

  @Test
  void budgetIsComputedFromClippedRangesNotNextPlan() throws IOException {
    var next = plan("plan-2", "fp-2", START.plusSeconds(60), END.plusSeconds(60), 5);
    fixture.reply =
        q -> q.start().equals(END) ? page(q, range(4, 5), null) : page(q, range(1, 2), null);
    assertEquals(
        AcquisitionLifecycle.STAGED,
        fixture.runner().refresh(previous, next, NEW_ID, Duration.ofMinutes(1)).state());
    assertEquals(8, fixture.calls.size());
  }

  @Test
  void interruptedRefreshWithoutRevisionIsDeadlineNotPendingReview() throws IOException {
    fixture.reply =
        q -> {
          throw new com.melg.trading.core.marketdata.AcquisitionException(
              com.melg.trading.core.marketdata.AcquisitionException.Category.MD_DEADLINE,
              "deadline in refresh");
        };
    var first = fixture.runner().refresh(previous, previous, NEW_ID, OVERLAP);
    assertEquals(AcquisitionLifecycle.DEADLINE, first.state());
    var resumed = fixture.runner().collect(previous, NEW_ID);
    assertEquals(AcquisitionLifecycle.DEADLINE, resumed.state());
    assertNull(resumed.category());
    assertEquals(0, fixture.stages);
  }

  @Test
  void gainedTradeDateWithChangedOverlapNeedsReview() throws IOException {
    var gained =
        previous.candidates().stream()
            .map(c ->
                c.root().equals("NQ")
                    ? new com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate(
                        c.root(),
                        c.venue(),
                        c.contractId(),
                        c.ticker(),
                        c.expiry(),
                        c.tickSize(),
                        List.of(
                            java.time.LocalDate.parse("2026-12-15"),
                            java.time.LocalDate.parse("2026-12-16")))
                    : c)
            .toList();
    var next =
        new com.melg.trading.core.marketdata.AcquisitionPlan(
            "plan-2",
            previous.asOf(),
            previous.windowStart(),
            previous.windowEnd(),
            previous.warmup(),
            previous.requestedCoverage(),
            previous.actualCoverage(),
            gained,
            previous.scheduleVersion(),
            previous.scheduleHash(),
            previous.attemptBudget(),
            "fp-2",
            previous.source(),
            previous.account(),
            previous.openSessions(),
            previous.planningAttempts(),
            previous.rightsReference());
    changedOverlap();
    var result = fixture.runner().refresh(previous, next, NEW_ID, OVERLAP);
    assertEquals(AcquisitionLifecycle.PENDING_REVIEW, result.state());
    assertEquals(0, fixture.stages);
  }

  private void changedOverlap() {
    fixture.reply =
        q -> page(q, List.of(row(START, "101"), row(START.plusSeconds(60), "100")), null);
  }

  private CollectionOutcome refresh() throws IOException {
    return fixture.runner().refresh(previous, previous, NEW_ID, OVERLAP);
  }
}
