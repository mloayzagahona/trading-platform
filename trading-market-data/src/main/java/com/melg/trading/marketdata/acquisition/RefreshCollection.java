package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_ARCHIVE_INVALID;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;
import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

final class RefreshCollection {
  private final DataAccessGate gate;
  private final MarketDataPageProvider provider;
  private final RawPageArchive archive;
  private final AcquisitionCheckpoint checkpoints;
  private final Path root;
  private final Instant deadline;
  private final Clock clock;

  record Prepared(String digest, Kind kind) {
    enum Kind {
      READY,
      PENDING_REVIEW,
      INCOMPLETE
    }

    static Prepared ready(String digest) {
      return new Prepared(Objects.requireNonNull(digest), Kind.READY);
    }

    static Prepared pendingReview() {
      return new Prepared(null, Kind.PENDING_REVIEW);
    }

    static Prepared incomplete() {
      return new Prepared(null, Kind.INCOMPLETE);
    }

    boolean isReady() {
      return kind == Kind.READY;
    }

    boolean isPendingReview() {
      return kind == Kind.PENDING_REVIEW;
    }

    boolean isIncomplete() {
      return kind == Kind.INCOMPLETE;
    }
  }

  record StageReceipt(String fingerprint, String datasetId, String digest, boolean direct) {
    StageReceipt {
      if (fingerprint == null
          || !AcquisitionFiles.safeComponent(datasetId)
          || !AcquisitionFiles.isDigest(digest)) {
        throw RevisionEvidence.invalid();
      }
    }
  }

  record Intent(
      String previousPlanId,
      StageReceipt previous,
      String nextFingerprint,
      Duration overlap,
      String unchangedDigest) {
    Intent {
      if (!AcquisitionFiles.safeComponent(previousPlanId)
          || previous == null
          || nextFingerprint == null
          || overlap == null
          || (unchangedDigest != null && !AcquisitionFiles.isDigest(unchangedDigest))) {
        throw RevisionEvidence.invalid();
      }
    }
  }

  RefreshCollection(
      DataAccessGate gate,
      MarketDataPageProvider provider,
      RawPageArchive archive,
      AcquisitionCheckpoint checkpoints,
      Path root,
      Instant deadline,
      Clock clock) {
    this.gate = gate;
    this.provider = provider;
    this.archive = archive;
    this.checkpoints = checkpoints;
    this.root = root;
    this.deadline = deadline;
    this.clock = clock;
  }

  void recordStage(AcquisitionPlan plan, DatasetId id, String digest, boolean direct)
      throws IOException {
    AcquisitionFiles.writeRecord(
        receiptPath(plan.planId()),
        new StageReceipt(plan.requestFingerprint(), id.value(), digest, direct));
  }

  private void requireScope(AcquisitionPlan plan, String datasetId) {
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

  Optional<Prepared> resume(AcquisitionPlan plan, DatasetId id) throws IOException {
    String refreshId = RevisionEvidence.refreshId(plan, id);
    var intent = readIntent(refreshId).orElse(null);
    if (intent == null) {
      if (RevisionEvidence.read(root, refreshId).isPresent()) throw RevisionEvidence.invalid();
      return Optional.empty();
    }
    return Optional.of(resolve(plan, id, refreshId, intent));
  }

  Prepared prepare(AcquisitionPlan previous, AcquisitionPlan next, DatasetId id, Duration overlap)
      throws IOException {
    RefreshWindow window = RefreshWindow.forPlan(next, previous, overlap);
    String refreshId = RevisionEvidence.refreshId(next, id);
    var intent = readIntent(refreshId).orElse(null);
    if (intent != null) {
      if (!intent.previousPlanId().equals(previous.planId())
          || !intent.previous().fingerprint().equals(previous.requestFingerprint())
          || !intent.overlap().equals(overlap)) throw invalidPlan();
      Prepared prepared = resolve(next, id, refreshId, intent);
      if (!prepared.isIncomplete()) return prepared;
      requireScope(previous, intent.previous().datasetId());
    } else {
      if (!AcquisitionFiles.safeComponent(previous.planId())
          || !AcquisitionFiles.safeComponent(previous.requestFingerprint())) throw invalidPlan();
      if (RevisionEvidence.read(root, refreshId).isPresent()
          || Files.exists(artifact(next.planId(), id.value()))) throw invalidPlan();
      var receipt =
          AcquisitionFiles.readRecord(receiptPath(previous.planId()), StageReceipt.class)
              .orElseThrow(RefreshCollection::invalidPlan);
      if (!receipt.fingerprint().equals(previous.requestFingerprint())
          || receipt.datasetId().equals(id.value())) throw invalidPlan();
      requireScope(previous, receipt.datasetId());
      intent = new Intent(previous.planId(), receipt, next.requestFingerprint(), overlap, null);
      AcquisitionFiles.writeRecord(intentPath(refreshId), intent);
    }
    var receipt = intent.previous();
    Runnable requireBoth =
        () -> {
          requireScope(previous, receipt.datasetId());
          requireScope(next, id.value());
        };
    requireBoth.run();
    List<MinuteBar> prior;
    if (receipt.direct()) {
      var replay =
          new RangeFetchLoop(
              provider, archive, checkpoints, previous, deadline, clock, null, requireBoth);
      prior =
          replay.replayComplete().values().stream()
              .sorted(
                  Comparator.comparing(MinuteBar::contractId).thenComparing(MinuteBar::barStart))
              .toList();
      verifyDigest(previous, root, prior, receipt.digest(), new DatasetId(receipt.datasetId()));
    } else {
      prior = verifiedRows(previous, new DatasetId(receipt.datasetId()), receipt.digest());
    }
    var matching = matchingContracts(previous, next);
    var ranges = new HashMap<String, List<PlannedRange>>();
    for (var candidate : next.candidates()) {
      ranges.put(
          candidate.contractId(),
          matching.contains(candidate.contractId())
              ? window.refetchRanges()
              : List.of(next.actualCoverage()));
    }
    String fingerprint =
        AcquisitionFiles.digest(JSON.writeValueAsBytes(List.of(refreshId, intent)));
    var loop =
        new RangeFetchLoop(
            provider,
            archive,
            checkpoints,
            refreshPlan(
                next, refreshId, fingerprint, ScheduleRules.budgetForRanges(ranges.values())),
            deadline,
            clock,
            ranges,
            requireBoth);
    var fresh = loop.fetch();
    PlannedRange review = RefreshWindow.reviewRange(next, previous, overlap);
    var changes = changedKeys(prior, fresh, matching, review);
    var combined = new TreeMap<>(fresh);
    for (MinuteBar bar : prior) {
      if (matching.contains(bar.contractId())
          && window.reuseRanges().stream()
              .anyMatch(range -> RefreshWindow.contains(range, bar.barStart()))) {
        combined.put(RangeFetchLoop.key(bar), bar);
      }
    }
    requireBoth.run();
    String digest =
        AcquisitionRunner.canonicalize(
            next, root, artifact(next.planId(), id.value()), combined.values(), id);
    loop.complete();
    if (changes.isEmpty()) {
      AcquisitionFiles.writeRecord(
          intentPath(refreshId),
          new Intent(previous.planId(), receipt, next.requestFingerprint(), overlap, digest));
      return Prepared.ready(digest);
    }
    RevisionEvidence.write(
        root,
        new RevisionEvidence(
            refreshId,
            previous.planId(),
            receipt.datasetId(),
            next.planId(),
            id.value(),
            receipt.digest(),
            digest,
            review,
            changes.size(),
            AcquisitionFiles.digest(JSON.writeValueAsBytes(changes)),
            RevisionEvidence.ApprovalStatus.PENDING_REVIEW,
            null,
            null));
    return Prepared.pendingReview();
  }

  private Prepared resolve(AcquisitionPlan next, DatasetId id, String refreshId, Intent intent)
      throws IOException {
    if (!next.requestFingerprint().equals(intent.nextFingerprint())) throw invalidPlan();
    var revision = RevisionEvidence.read(root, refreshId).orElse(null);
    String digest = intent.unchangedDigest();
    if (revision != null) {
      if (digest != null
          || !revision.newPlanId().equals(next.planId())
          || !revision.newDatasetId().equals(id.value())
          || !revision.previousPlanId().equals(intent.previousPlanId())
          || !revision.previousDatasetId().equals(intent.previous().datasetId())
          || !revision.previousLogicalDigest().equals(intent.previous().digest()))
        throw RevisionEvidence.invalid();
      if (revision.approvalStatus() == RevisionEvidence.ApprovalStatus.REJECTED)
        throw invalidPlan();
      if (revision.approvalStatus() == RevisionEvidence.ApprovalStatus.APPROVED)
        digest = revision.newLogicalDigest();
      if (revision.approvalStatus() == RevisionEvidence.ApprovalStatus.PENDING_REVIEW)
        return Prepared.pendingReview();
    }
    if (digest == null) return Prepared.incomplete();
    verifiedRows(next, id, digest);
    return Prepared.ready(digest);
  }

  private List<MinuteBar> verifiedRows(AcquisitionPlan plan, DatasetId id, String digest)
      throws IOException {
    var path = artifact(plan.planId(), id.value());
    AcquisitionFiles.rejectSymlinks(path);
    var metadata = AcquisitionRunner.metadata(plan, root, id);
    try (var stream = CanonicalM1.open(path, metadata)) {
      var rows = stream.toList();
      verifyDigest(plan, root, rows, digest, id);
      return rows;
    }
  }

  private static void verifyDigest(
      AcquisitionPlan plan, Path root, List<MinuteBar> rows, String digest, DatasetId datasetId)
      throws IOException {
    var metadata = AcquisitionRunner.metadata(plan, root, datasetId);
    var coverage = MinuteCoverage.assess(metadata, rows.stream());
    if (!CanonicalM1.logicalDigest(rows, coverage, CanonicalM1.metadataDigest(metadata))
        .equals(digest)) {
      throw new AcquisitionException(
          MD_ARCHIVE_INVALID, "Verified rows do not match refresh lineage");
    }
  }

  private static HashSet<String> matchingContracts(AcquisitionPlan previous, AcquisitionPlan next) {
    var known =
        previous.candidates().stream()
            .collect(Collectors.toMap(ContractCandidate::contractId, c -> c));
    var matches = new HashSet<String>();
    if (previous.source().equals(next.source()) && previous.account().equals(next.account())) {
      for (var candidate : next.candidates()) {
        var previousCandidate = known.get(candidate.contractId());
        if (previousCandidate != null && sameContractIdentity(previousCandidate, candidate))
          matches.add(candidate.contractId());
      }
    }
    return matches;
  }

  private static boolean sameContractIdentity(ContractCandidate previous, ContractCandidate next) {
    return previous.root().equals(next.root())
        && previous.venue().equals(next.venue())
        && previous.contractId().equals(next.contractId())
        && previous.ticker().equals(next.ticker())
        && previous.expiry().equals(next.expiry())
        && previous.tickSize().equals(next.tickSize());
  }

  private static TreeSet<String> changedKeys(
      List<MinuteBar> prior,
      Map<String, MinuteBar> fresh,
      HashSet<String> matching,
      PlannedRange review) {
    var changed = new TreeSet<String>();
    var previous = new HashMap<String, MinuteBar>();
    for (MinuteBar bar : prior) {
      if (matching.contains(bar.contractId()) && RefreshWindow.contains(review, bar.barStart())) {
        String key = RangeFetchLoop.key(bar);
        previous.put(key, bar);
        if (!bar.equals(fresh.get(key))) changed.add(key);
      }
    }
    for (var entry : fresh.entrySet()) {
      var bar = entry.getValue();
      if (matching.contains(bar.contractId())
          && RefreshWindow.contains(review, bar.barStart())
          && !Objects.equals(bar, previous.get(entry.getKey()))) changed.add(entry.getKey());
    }
    return changed;
  }

  private static AcquisitionPlan refreshPlan(
      AcquisitionPlan next, String id, String fingerprint, int attemptBudget) {
    return new AcquisitionPlan(
        id,
        next.asOf(),
        next.windowStart(),
        next.windowEnd(),
        next.warmup(),
        next.requestedCoverage(),
        next.actualCoverage(),
        next.candidates(),
        next.scheduleVersion(),
        next.scheduleHash(),
        attemptBudget,
        fingerprint,
        next.source(),
        next.account(),
        next.openSessions(),
        next.planningAttempts(),
        next.productSessions(),
        next.rightsReference());
  }

  private Optional<Intent> readIntent(String id) throws IOException {
    return AcquisitionFiles.readRecord(intentPath(id), Intent.class);
  }

  private Path intentPath(String id) {
    return root.resolve("refresh-intents").resolve(id + ".json");
  }

  private Path receiptPath(String id) {
    return root.resolve("collections").resolve(id + ".json");
  }

  private Path artifact(String plan, String dataset) {
    return root.resolve("artifacts").resolve(plan).resolve(dataset);
  }

  private static AcquisitionException invalidPlan() {
    return new AcquisitionException(
        MD_PLAN_INVALID, "Refresh lineage or decision does not permit staging");
  }
}
