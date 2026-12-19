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
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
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
  private final HistoricalMarketDataProvider provider;
  private final RawPageArchive archive;
  private final AcquisitionCheckpoint checkpoints;
  private final Path root;
  private final Instant deadline;
  private final Clock clock;

  record Prepared(String digest) {
    boolean pending() {
      return digest == null;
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
      HistoricalMarketDataProvider provider,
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
      if (!prepared.pending() || RevisionEvidence.read(root, refreshId).isPresent())
        return prepared;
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
      intent = new Intent(previous.planId(), receipt, next.requestFingerprint(), overlap, null);
      AcquisitionFiles.writeRecord(intentPath(refreshId), intent);
    }
    var receipt = intent.previous();
    gate.require(
        new AccessScope(
            AccessScope.Operation.ACQUIRE,
            previous.planId(),
            previous.source(),
            previous.account(),
            receipt.datasetId(),
            null),
        clock.instant());
    List<MinuteBar> prior;
    if (receipt.direct()) {
      var replay = new RangeFetchLoop(provider, archive, checkpoints, previous, deadline, clock);
      prior =
          replay.replayComplete().values().stream()
              .sorted(
                  Comparator.comparing(MinuteBar::contractId).thenComparing(MinuteBar::barStart))
              .toList();
      verifyDigest(previous, prior, receipt.digest());
    } else {
      prior = verifiedRows(previous, receipt.datasetId(), receipt.digest());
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
            refreshPlan(next, refreshId, fingerprint),
            deadline,
            clock,
            ranges);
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
    String digest =
        AcquisitionRunner.canonicalize(
            next, artifact(next.planId(), id.value()), combined.values());
    loop.complete();
    if (changes.isEmpty()) {
      AcquisitionFiles.writeRecord(
          intentPath(refreshId),
          new Intent(previous.planId(), receipt, next.requestFingerprint(), overlap, digest));
      return new Prepared(digest);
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
            "PENDING_REVIEW",
            null,
            null));
    return new Prepared(null);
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
      if (revision.approvalStatus().equals("REJECTED")) throw invalidPlan();
      if (revision.approvalStatus().equals("APPROVED")) digest = revision.newLogicalDigest();
    }
    if (digest != null) verifiedRows(next, id.value(), digest);
    return new Prepared(digest);
  }

  private List<MinuteBar> verifiedRows(AcquisitionPlan plan, String id, String digest)
      throws IOException {
    var path = artifact(plan.planId(), id);
    AcquisitionFiles.rejectSymlinks(path);
    var metadata = AcquisitionRunner.metadata(plan);
    try (var stream = CanonicalM1.open(path, metadata)) {
      var rows = stream.toList();
      verifyDigest(plan, rows, digest);
      return rows;
    }
  }

  private static void verifyDigest(AcquisitionPlan plan, List<MinuteBar> rows, String digest) {
    var metadata = AcquisitionRunner.metadata(plan);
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
        if (candidate.equals(known.get(candidate.contractId())))
          matches.add(candidate.contractId());
      }
    }
    return matches;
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

  private static AcquisitionPlan refreshPlan(AcquisitionPlan next, String id, String fingerprint) {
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
        next.attemptBudget(),
        fingerprint,
        next.source(),
        next.account(),
        next.openSessions(),
        next.planningAttempts());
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
