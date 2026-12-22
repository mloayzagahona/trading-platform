package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.*;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RetryState;
import com.melg.trading.marketdata.dataset.M1Exception;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

final class RangeFetchLoop {
  private final MarketDataPageProvider provider;
  private final RawPageArchive archive;
  private final AcquisitionCheckpoint checkpoints;
  private final AcquisitionPlan plan;
  private final Instant deadline;
  private final Clock clock;
  private final List<String> candidateIds;
  private final List<Target> targets;
  private final Runnable requireAccess;

  private record Target(ContractCandidate candidate, PlannedRange interval, String id) {}

  private record ArchivedPage(MinutePages.Page page, String digest) {}

  private final Map<String, RangeProgress> ranges = new TreeMap<>();
  private final Map<String, MinuteBar> bars = new TreeMap<>();
  private final Map<String, LocalDate> vendorLabels = new TreeMap<>();
  private int attempts;
  private boolean requery;
  private boolean durable;

  RangeFetchLoop(
      MarketDataPageProvider provider,
      RawPageArchive archive,
      AcquisitionCheckpoint checkpoints,
      AcquisitionPlan plan,
      Instant deadline,
      Clock clock)
      throws IOException {
    this(provider, archive, checkpoints, plan, deadline, clock, null, () -> {});
  }

  RangeFetchLoop(
      MarketDataPageProvider provider,
      RawPageArchive archive,
      AcquisitionCheckpoint checkpoints,
      AcquisitionPlan plan,
      Instant deadline,
      Clock clock,
      Map<String, List<PlannedRange>> requestedRanges,
      Runnable requireAccess)
      throws IOException {
    this.requireAccess = requireAccess;
    requireAccess.run();
    this.provider = provider;
    this.archive = archive;
    this.checkpoints = checkpoints;
    this.plan = plan;
    this.clock = clock;
    candidateIds = plan.candidates().stream().map(ContractCandidate::contractId).sorted().toList();
    attempts = plan.planningAttempts();
    targets = new ArrayList<>();
    for (var candidate : plan.candidates()) {
      String id = candidate.contractId();
      PlannedRange contract =
          ScheduleRules.contractRange(
              candidate, plan.sessionsFor(candidate), plan.actualCoverage());
      if (contract == null) continue;
      if (requestedRanges == null) {
        targets.add(new Target(candidate, contract, id));
      } else {
        var intervals = requestedRanges.get(id);
        for (int i = 0; i < intervals.size(); i++) {
          PlannedRange clipped = ScheduleRules.intersection(contract, intervals.get(i));
          if (clipped != null) targets.add(new Target(candidate, clipped, id + "-r" + i));
        }
      }
    }
    var saved = checkpoints.load(plan.planId()).orElse(null);
    if (saved != null) {
      if (!plan.requestFingerprint().equals(saved.requestFingerprint())
          || !plan.actualCoverage().equals(saved.frozenRange())
          || !candidateIds.equals(saved.candidateContractIds())
          || !targets.stream()
              .map(Target::id)
              .collect(java.util.stream.Collectors.toSet())
              .containsAll(saved.ranges().keySet())) {
        throw new AcquisitionException(MD_PLAN_INVALID, "Checkpoint does not match frozen plan");
      }
      ranges.putAll(saved.ranges());
      attempts = Math.max(attempts, saved.attempts());
      requery = saved.retryState() == RetryState.REQUERY;
      durable = true;
    }
    var ledger = checkpoints.attempts(plan.planId()).orElse(null);
    if (ledger != null && !plan.requestFingerprint().equals(ledger.fingerprint())) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Attempt history does not match frozen plan");
    }
    if (ledger != null) attempts = Math.max(attempts, ledger.count());
    this.deadline = deadline;
  }

  Map<String, MinuteBar> fetch() throws IOException {
    for (Target target : targets) {
      var range = ranges.get(target.id());
      var seen = new HashSet<String>();
      if (range != null) replay(target, range, seen);
      if (range == null || range.cursor() != null || range.nextPageOrdinal() == 0)
        fetch(target, range, seen);
    }
    return bars;
  }

  Map<String, MinuteBar> replayComplete() throws IOException {
    for (Target target : targets) {
      var range = ranges.get(target.id());
      if (range == null || range.status() != RangeStatus.COMPLETE) throw invalidCheckpoint();
      replay(target, range, new HashSet<>());
    }
    return bars;
  }

  Map<String, LocalDate> vendorLabels() {
    return Collections.unmodifiableMap(new TreeMap<>(vendorLabels));
  }

  private void fetch(Target target, RangeProgress range, HashSet<String> seen) throws IOException {
    String cursor = range == null ? null : range.cursor();
    int ordinal = range == null ? 0 : range.nextPageOrdinal();
    String verifiedKey = range == null ? null : range.lastVerifiedKey();
    int epoch = range == null ? 0 : range.requeryEpoch();
    do {
      requireAccess.run();
      if (!clock.instant().isBefore(deadline))
        throw new AcquisitionException(MD_DEADLINE, "Collection deadline reached");
      var query = query(target, cursor);
      var archived = adoptArchived(target, query, ordinal, epoch);
      MinutePages.Page page;
      String digest;
      if (archived != null) {
        page = archived.page();
        digest = archived.digest();
        acceptPage(page, verifiedKey, seen);
      } else {
        if (attempts >= plan.attemptBudget())
          throw new AcquisitionException(MD_BUDGET_DENIED, "Collection attempt budget exhausted");
        RawPage raw;
        try {
          raw = provider.fetch(query, this::recordAttempt);
        } catch (UncheckedIOException e) {
          requireAccess.run();
          throw e.getCause();
        } catch (AcquisitionException e) {
          requireAccess.run();
          if (e.category() != MD_DEADLINE && durable) save();
          throw e;
        }
        requireAccess.run();
        if (cursor != null && !requery && raw.status() == RawPage.Status.CURSOR_EXPIRED) {
          if (!query.requestIdentity().equals(raw.requestIdentity())) throw invalidContinuation();
          seen.clear();
          cursor = null;
          ordinal = 0;
          verifiedKey = null;
          epoch++;
          requery = true;
          ranges.put(
              target.id(), new RangeProgress(null, 0, null, null, RangeStatus.FETCHING, epoch));
          save();
          continue;
        }
        page = MinutePages.verify(raw, query, target.candidate());
        acceptPage(page, verifiedKey, seen);
        requireAccess.run();
        digest =
            archive.store(
                plan.planId(),
                plan.requestFingerprint(),
                pageId(target, ordinal, epoch),
                query.requestIdentity(),
                raw,
                clock.instant());
      }
      if (!page.rows().isEmpty()) verifiedKey = key(page.rows().getLast());
      cursor = page.cursor();
      ranges.put(
          target.id(),
          new RangeProgress(cursor, ++ordinal, digest, verifiedKey, RangeStatus.FETCHING, epoch));
      if (cursor == null) requery = false;
      save();
      durable = true;
      if (cursor == null) return;
    } while (true);
  }

  private ArchivedPage adoptArchived(Target target, MinuteQuery query, int ordinal, int epoch)
      throws IOException {
    var metadata =
        archive.provenance(plan.requestFingerprint(), pageId(target, ordinal, epoch)).orElse(null);
    if (metadata == null) return null;
    if (!metadata.planId().equals(plan.planId())
        || !metadata.requestIdentity().equals(query.requestIdentity())) {
      throw new AcquisitionException(
          MD_ARCHIVE_INVALID, "Durable page lineage does not match request");
    }
    var page =
        MinutePages.parse(
            archive.loadVerified(metadata.responseDigest()), query, target.candidate());
    if (page.cursor() != null && page.cursor().equals(query.cursor())) throw invalidContinuation();
    return new ArchivedPage(page, metadata.responseDigest());
  }

  private void replay(Target target, RangeProgress range, HashSet<String> seen) throws IOException {
    String cursor = null;
    String digest = null;
    String lastKey = null;
    for (int ordinal = 0; ordinal < range.nextPageOrdinal(); ordinal++) {
      requireAccess.run();
      if (ordinal > 0 && cursor == null) throw invalidCheckpoint();
      var query = query(target, cursor);
      var metadata =
          archive
              .provenance(plan.requestFingerprint(), pageId(target, ordinal, range.requeryEpoch()))
              .orElseThrow(() ->
                  new AcquisitionException(MD_ARCHIVE_INVALID, "Missing durable page lineage"));
      if (!metadata.planId().equals(plan.planId())
          || !metadata.requestIdentity().equals(query.requestIdentity())) {
        throw new AcquisitionException(
            MD_ARCHIVE_INVALID, "Durable page lineage does not match request");
      }
      digest = metadata.responseDigest();
      var page = MinutePages.parse(archive.loadVerified(digest), query, target.candidate());
      acceptPage(page, lastKey, seen);
      if (!page.rows().isEmpty()) lastKey = key(page.rows().getLast());
      cursor = page.cursor();
    }
    if (!Objects.equals(digest, range.lastDurablePageDigest())
        || !Objects.equals(cursor, range.cursor())
        || !Objects.equals(lastKey, range.lastVerifiedKey())) throw invalidCheckpoint();
  }

  void complete() throws IOException {
    requireAccess.run();
    if (ranges.isEmpty()) return;
    ranges.replaceAll((id, range) ->
        new RangeProgress(
            null,
            range.nextPageOrdinal(),
            range.lastDurablePageDigest(),
            range.lastVerifiedKey(),
            RangeStatus.COMPLETE,
            range.requeryEpoch()));
    save();
  }

  private void recordAttempt() {
    requireAccess.run();
    if (attempts >= plan.attemptBudget()) {
      throw new AcquisitionException(MD_BUDGET_DENIED, "Collection attempt budget exhausted");
    }
    if (!clock.instant().isBefore(deadline)) {
      throw new AcquisitionException(MD_DEADLINE, "Collection deadline reached");
    }
    try {
      checkpoints.recordAttempt(
          plan.planId(),
          new AcquisitionCheckpoint.AttemptLedger(plan.requestFingerprint(), ++attempts, deadline));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (!clock.instant().isBefore(deadline)) {
      throw new AcquisitionException(MD_DEADLINE, "Collection deadline reached");
    }
  }

  private void save() throws IOException {
    checkpoints.save(
        new Checkpoint(
            plan.planId(),
            plan.requestFingerprint(),
            plan.actualCoverage(),
            candidateIds,
            ranges,
            attempts,
            deadline,
            requery ? RetryState.REQUERY : RetryState.NONE));
  }

  private MinuteQuery query(Target target, String cursor) {
    return new MinuteQuery(
        plan.source(),
        target.candidate().contractId(),
        target.candidate().ticker(),
        target.interval().startInclusive(),
        target.interval().endExclusive(),
        cursor,
        deadline);
  }

  private static String pageId(Target target, int ordinal, int requeryEpoch) {
    return target.id() + (requeryEpoch == 0 ? "" : "-q" + requeryEpoch) + "-" + ordinal;
  }

  static String key(MinuteBar bar) {
    return bar.contractId() + "@" + bar.barStart();
  }

  private void acceptPage(MinutePages.Page page, String lastKey, HashSet<String> seen) {
    if (page.cursor() != null && !seen.add(page.cursor())) throw invalidContinuation();
    MinuteBar last = lastKey == null ? null : bars.get(lastKey);
    for (MinuteBar bar : page.rows()) {
      if (last != null && !bar.barStart().isAfter(last.barStart()) && !bars.containsKey(key(bar))) {
        throw invalidContinuation();
      }
    }
    merge(page.rows(), page.vendorSessionEndDates());
    if (page.rows().isEmpty()) {
      if (page.cursor() != null) throw invalidContinuation();
    } else if (last != null && !page.rows().getLast().barStart().isAfter(last.barStart())) {
      throw invalidContinuation();
    }
  }

  private void merge(List<MinuteBar> rows, Map<String, LocalDate> labels) {
    for (MinuteBar bar : rows) {
      String key = key(bar);
      var previous = bars.putIfAbsent(key, bar);
      if (previous != null && !previous.equals(bar))
        throw new M1Exception(M1Exception.Code.M1_KEY_CONFLICT, "Conflicting minute key");
      LocalDate label = labels.get(key);
      if (label != null) {
        var existing = vendorLabels.putIfAbsent(key, label);
        if (existing != null && !existing.equals(label))
          throw new AcquisitionException(MD_RESPONSE_INVALID, "Conflicting vendor session label");
      }
    }
  }

  private static AcquisitionException invalidContinuation() {
    return new AcquisitionException(MD_RESPONSE_INVALID, "Invalid or repeated continuation");
  }

  private static AcquisitionException invalidCheckpoint() {
    return new AcquisitionException(
        MD_CHECKPOINT_INVALID, "Checkpoint page position does not match archive");
  }
}
