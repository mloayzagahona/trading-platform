package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.*;
import static com.melg.trading.marketdata.acquisition.AcquisitionLifecycle.*;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketDataMetadata.ScheduleVersion;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.M1Exception;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Collects and stages a frozen dataset without publishing it. */
public final class AcquisitionRunner {
  private final DataAccessGate gate;
  private final MarketDataPageProvider provider;
  private final RawPageArchive archive;
  private final AcquisitionCheckpoint checkpoints;
  private final Function<MarketDataMetadata, DatasetStager> stagers;
  private final Path root;
  private final Instant deadline;
  private final Clock clock;
  private final RefreshCollection refreshCollection;
  private final Path gapFillSnapshotDirectory;

  public AcquisitionRunner(
      DataAccessGate gate,
      MarketDataPageProvider provider,
      RawPageArchive archive,
      AcquisitionCheckpoint checkpoints,
      Function<MarketDataMetadata, DatasetStager> stagers,
      Path acquisitionRoot,
      Instant deadline,
      Clock clock) {
    this(gate, provider, archive, checkpoints, stagers, acquisitionRoot, deadline, clock, null);
  }

  public AcquisitionRunner(
      DataAccessGate gate,
      MarketDataPageProvider provider,
      RawPageArchive archive,
      AcquisitionCheckpoint checkpoints,
      Function<MarketDataMetadata, DatasetStager> stagers,
      Path acquisitionRoot,
      Instant deadline,
      Clock clock,
      Path gapFillSnapshotDirectory) {
    this.gate = gate;
    this.provider = provider;
    this.archive = archive;
    this.checkpoints = checkpoints;
    this.stagers = stagers;
    this.root = acquisitionRoot;
    this.deadline = deadline;
    this.clock = clock;
    this.gapFillSnapshotDirectory = gapFillSnapshotDirectory;
    this.refreshCollection =
        new RefreshCollection(gate, provider, archive, checkpoints, root, deadline, clock);
  }

  public CollectionOutcome collect(AcquisitionPlan plan, DatasetId id) throws IOException {
    return authorized(
        plan,
        id,
        () -> {
          var refresh = refreshCollection.resume(plan, id);
          if (refresh.isPresent()) return finishRefresh(plan, id, refresh.orElseThrow());
          var loop =
              new RangeFetchLoop(
                  provider,
                  archive,
                  checkpoints,
                  plan,
                  deadline,
                  clock,
                  null,
                  () -> requireAccess(plan, id.value()));
          var bars = loop.fetch();
          requireAccess(plan, id.value());
          var result = LabelReconciliation.reconcile(plan, bars, loop.vendorLabels());
          DataQualityReport.write(root, plan, id, result);
          if (result.blocked())
            throw new AcquisitionException(
                MD_LABEL_UNRESOLVED, "Vendor labels could not be mapped unambiguously");
          MarketDataMetadata metadata = metadata(plan, root, id);
          Collection<MinuteBar> rows = bars.values();
          if (gapFillSnapshotDirectory != null) {
            var snapshot = DatabentoGapFill.read(gapFillSnapshotDirectory);
            var merged = DatabentoGapFill.merge(plan, metadata, bars, snapshot);
            snapshot.copyTo(root);
            rows = merged.bars().values();
            metadata = merged.metadata();
          }
          Path artifact = artifact(plan, id);
          String digest = canonicalize(plan, root, artifact, rows, id, metadata);
          loop.complete();
          return stage(plan, id, artifact, digest, true, metadata);
        });
  }

  public CollectionOutcome refresh(
      AcquisitionPlan previous, AcquisitionPlan next, DatasetId newId, Duration overlap)
      throws IOException {
    return authorized(
        next,
        newId,
        () ->
            finishRefresh(next, newId, refreshCollection.prepare(previous, next, newId, overlap)));
  }

  public boolean approveRefresh(String refreshPlanId, String reviewer, boolean approve)
      throws IOException {
    if (reviewer == null || reviewer.isBlank())
      throw new IllegalArgumentException("Reviewer must not be blank");
    AcquisitionFiles.createDirectories(root);
    try (var channel = openLock();
        var lock = tryLock(channel)) {
      if (lock == null) return false;
      var revision = RevisionEvidence.read(root, refreshPlanId).orElse(null);
      if (revision == null
          || revision.approvalStatus() != RevisionEvidence.ApprovalStatus.PENDING_REVIEW)
        return false;
      RevisionEvidence.write(root, revision.decide(reviewer, clock.instant(), approve));
      return true;
    }
  }

  private CollectionOutcome finishRefresh(
      AcquisitionPlan plan, DatasetId id, RefreshCollection.Prepared prepared) throws IOException {
    if (prepared.isPendingReview())
      return failure(PENDING_REVIEW, null, "Refresh review not yet approved");
    if (prepared.isIncomplete())
      return failure(DEADLINE, null, "Refresh incomplete; resume with the previous plan");
    return stage(plan, id, artifact(plan, id), prepared.digest(), false);
  }

  private FileChannel openLock() throws IOException {
    AcquisitionFiles.rejectSymlinks(root.resolve("collection.lock"));
    return FileChannel.open(
        root.resolve("collection.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
  }

  private CollectionOutcome authorized(AcquisitionPlan plan, DatasetId id, Operation operation)
      throws IOException {
    try {
      requireAccess(plan, id.value());
      if (!AcquisitionFiles.safeComponent(plan.planId())
          || !AcquisitionFiles.safeComponent(id.value())) {
        throw new AcquisitionException(MD_PLAN_INVALID, "Unsafe plan or dataset identity");
      }
      AcquisitionFiles.createDirectories(root);
      try (var channel = openLock();
          var lock = tryLock(channel)) {
        if (lock == null)
          return failure(FAILED, MD_BUDGET_DENIED.name(), "Collection writer already active");
        return operation.run();
      }
    } catch (DataAccessDeniedException e) {
      return failure(AUTH_BLOCKED, "DATA_ACCESS_DENIED", "Acquisition access denied");
    } catch (AcquisitionException e) {
      return switch (e.category()) {
        case MD_DEADLINE -> failure(DEADLINE, e.category().name(), "Collection deadline reached");
        case MD_BUDGET_DENIED ->
            hasDurableCheckpoint(plan)
                ? failure(DEADLINE, e.category().name(), "Collection attempt budget reached")
                : failure(FAILED, e.category().name(), "Acquisition rejected");
        case MD_COVERAGE_UNRESOLVED ->
            failure(QUALITY_BLOCKED, e.category().name(), "Eligible minutes remain unresolved");
        case MD_LABEL_UNRESOLVED ->
            failure(QUALITY_BLOCKED, e.category().name(), "Vendor labels could not be reconciled");
        case MD_ARCHIVE_INVALID ->
            failure(FAILED, e.category().name(), "Archive invalid; reconciliation required");
        default -> failure(FAILED, e.category().name(), "Acquisition rejected");
      };
    } catch (M1Exception e) {
      return switch (e.code()) {
        case M1_COVERAGE_UNRESOLVED ->
            failure(
                QUALITY_BLOCKED,
                MD_COVERAGE_UNRESOLVED.name(),
                "Eligible minutes remain unresolved");
        case M1_KEY_CONFLICT, M1_INPUT_INVALID ->
            failure(QUALITY_BLOCKED, MD_RESPONSE_INVALID.name(), "Invalid canonical minute data");
        case M1_ARTIFACT_INVALID ->
            failure(FAILED, MD_ARCHIVE_INVALID.name(), "Canonical artifact could not be verified");
      };
    }
  }

  private void requireAccess(AcquisitionPlan plan, String datasetId) {
    gate.require(
        new AccessScope(
            AccessScope.Operation.ACQUIRE,
            plan.planId(),
            plan.source(),
            plan.account(),
            datasetId,
            null),
        clock.instant());
  }

  private boolean hasDurableCheckpoint(AcquisitionPlan plan) throws IOException {
    return checkpoints.load(plan.planId()).isPresent();
  }

  private static FileLock tryLock(FileChannel channel) throws IOException {
    try {
      return channel.tryLock();
    } catch (OverlappingFileLockException e) {
      return null;
    }
  }

  static String canonicalize(
      AcquisitionPlan plan,
      Path root,
      Path artifact,
      Collection<MinuteBar> rows,
      DatasetId datasetId)
      throws IOException {
    return canonicalize(plan, root, artifact, rows, datasetId, metadata(plan, root, datasetId));
  }

  static String canonicalize(
      AcquisitionPlan plan,
      Path root,
      Path artifact,
      Collection<MinuteBar> rows,
      DatasetId datasetId,
      MarketDataMetadata metadata)
      throws IOException {
    AcquisitionFiles.rejectSymlinks(artifact);
    CoverageAssessment totals = MinuteCoverage.assess(metadata, rows.stream());
    if (totals.unknownMinutes() > 0) {
      throw new AcquisitionException(MD_COVERAGE_UNRESOLVED, "Eligible minutes remain unresolved");
    }
    String digest = CanonicalM1.write(artifact, rows.stream(), metadata);
    CoverageMapReport.write(
        root,
        plan,
        datasetId,
        totals,
        MinuteCoverage.assessBySession(metadata, rows.stream(), sessionSpans(plan)),
        digest);
    return digest;
  }

  /**
   * Session spans tiling each declared contract window exactly as {@link #metadata} closure-fills
   * it: one span per scheduled session, absorbing the gap before a session into that session's span
   * (the leading gap into the first, any trailing gap into the last), so the per-session walk sums
   * to the global assessment without overlap and without skipping any minute.
   */
  private static List<MinuteCoverage.SessionSpan> sessionSpans(AcquisitionPlan plan) {
    var spans = new ArrayList<MinuteCoverage.SessionSpan>();
    for (var candidate : plan.candidates()) {
      var contract =
          ScheduleRules.contractRange(
              candidate, plan.sessionsFor(candidate), plan.actualCoverage());
      if (contract == null) continue;
      var starts = new ArrayList<Instant>();
      var days = new ArrayList<LocalDate>();
      Instant cursor = contract.startInclusive();
      for (var open : plan.sessionsFor(candidate)) {
        var eligible = ScheduleRules.intersection(contract, open.range());
        if (eligible == null) continue;
        starts.add(cursor);
        days.add(open.tradingDate());
        cursor = eligible.endExclusive();
      }
      for (int i = 0; i < starts.size(); i++) {
        Instant end = i == starts.size() - 1 ? contract.endExclusive() : starts.get(i + 1);
        spans.add(
            new MinuteCoverage.SessionSpan(
                candidate.contractId(), days.get(i), starts.get(i), end));
      }
    }
    return List.copyOf(spans);
  }

  /**
   * Reconstructs the canonical metadata for a plan staged at {@code root}. When the root carries
   * persisted gap-fill evidence, the recorded lineage is re-attached so verification paths rebuild
   * the same metadata digest the artifact was written with; a fresh root reconstructs without it.
   */
  static MarketDataMetadata metadata(AcquisitionPlan plan, Path root, DatasetId datasetId)
      throws IOException {
    var contracts = new ArrayList<ContractTick>();
    var windows = new ArrayList<CoverageWindow>();
    var closed = new ArrayList<NoTradeEvidence>();
    for (var candidate : plan.candidates()) {
      String id = candidate.contractId();
      contracts.add(
          new ContractTick(
              candidate.root(), candidate.venue(), candidate.ticker(), id, candidate.tickSize()));
      var contract =
          ScheduleRules.contractRange(
              candidate, plan.sessionsFor(candidate), plan.actualCoverage());
      if (contract == null) continue;
      windows.add(new CoverageWindow(id, contract.startInclusive(), contract.endExclusive()));
      Instant cursor = contract.startInclusive();
      for (var open : plan.sessionsFor(candidate)) {
        var eligible = ScheduleRules.intersection(contract, open.range());
        if (eligible == null) continue;
        addClosures(closed, id, cursor, eligible.startInclusive());
        cursor = eligible.endExclusive();
      }
      addClosures(closed, id, cursor, contract.endExclusive());
    }
    var noTrade = NoTradeEvidenceFile.read(root, plan);
    var coverage = CoverageEvidenceFile.read(root, plan, datasetId);
    rejectConflictingMinutes(noTrade, coverage);
    closed.addAll(noTrade);
    closed.addAll(coverage);
    var base =
        new MarketDataMetadata(
            plan.source(),
            contracts,
            windows,
            new ScheduleVersion(plan.scheduleVersion(), plan.windowStart(), plan.windowEnd()),
            closed,
            Map.of("schedule", plan.scheduleHash()),
            new MarketDataMetadata.Rights(plan.rightsReference(), plan.source(), plan.account()));
    return DatabentoGapFill.withPersistedLineage(base, root);
  }

  private static void addClosures(
      ArrayList<NoTradeEvidence> evidence, String id, Instant start, Instant end) {
    for (Instant minute = start; minute.isBefore(end); minute = minute.plusSeconds(60)) {
      evidence.add(
          new NoTradeEvidence(
              id, minute, NoTradeEvidence.Kind.SCHEDULED_CLOSURE, "Frozen schedule"));
    }
  }

  /** Rejects one minute corroborated with conflicting kinds across the two evidence files. */
  private static void rejectConflictingMinutes(
      List<NoTradeEvidence> noTrade, List<NoTradeEvidence> coverage) {
    var kinds = new HashMap<Map.Entry<String, Instant>, NoTradeEvidence.Kind>();
    for (var item : noTrade) {
      kinds.put(Map.entry(item.contractId(), item.minuteStart()), item.kind());
    }
    for (var item : coverage) {
      var previous =
          kinds.putIfAbsent(Map.entry(item.contractId(), item.minuteStart()), item.kind());
      if (previous != null && previous != item.kind())
        throw new AcquisitionException(MD_METADATA_UNKNOWN, "Conflicting evidence for one minute");
    }
  }

  private Path artifact(AcquisitionPlan plan, DatasetId id) {
    return root.resolve("artifacts").resolve(plan.planId()).resolve(id.value());
  }

  private CollectionOutcome stage(
      AcquisitionPlan plan, DatasetId id, Path artifact, String digest, boolean direct)
      throws IOException {
    return stage(plan, id, artifact, digest, direct, metadata(plan, root, id));
  }

  private CollectionOutcome stage(
      AcquisitionPlan plan,
      DatasetId id,
      Path artifact,
      String digest,
      boolean direct,
      MarketDataMetadata metadata)
      throws IOException {
    requireAccess(plan, id.value());
    StagingResult result = stagers.apply(metadata).stage(id, artifact);
    if (result.status() == StagingResult.Status.STAGED) {
      requireAccess(plan, id.value());
      refreshCollection.recordStage(plan, id, digest, direct);
      return new CollectionOutcome(STAGED, null, null, id, digest, result, null, null);
    }
    String category = result.category() == null ? "DB_UNREACHABLE" : result.category();
    return new CollectionOutcome(FAILED, category, result.reason(), null, null, result, null, null);
  }

  private static CollectionOutcome failure(
      AcquisitionLifecycle state, String category, String reason) {
    return new CollectionOutcome(state, category, reason, null, null, null, null, null);
  }

  @FunctionalInterface
  private interface Operation {
    CollectionOutcome run() throws IOException;
  }
}
