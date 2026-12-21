package com.melg.trading.backtesting;

import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotHandle;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Merges pinned bars and causal rolls into one deterministic chronological event stream. */
public final class PinnedSnapshotReplay {
  private final RevocationGate revocations;

  public PinnedSnapshotReplay() {
    this(RevocationGate.NONE);
  }

  public PinnedSnapshotReplay(RevocationGate revocations) {
    this.revocations = Objects.requireNonNull(revocations, "revocations");
  }

  public void replay(
      SnapshotHandle pin,
      ReplayRange range,
      Instant warmupFrom,
      Map<MarketFrame, Integer> warmupBars,
      PlannedRange authorizedCoverage,
      ResearchReplaySink sink) {
    Objects.requireNonNull(pin, "pin");
    Objects.requireNonNull(range, "range");
    Objects.requireNonNull(warmupFrom, "warmupFrom");
    Objects.requireNonNull(warmupBars, "warmupBars");
    Objects.requireNonNull(authorizedCoverage, "authorizedCoverage");
    Objects.requireNonNull(sink, "sink");
    DatasetId id = pin.id();
    revocations.requireReadable(id);
    List<SnapshotBar> loaded = PinnedReplayBars.load(pin, range, warmupFrom, authorizedCoverage);
    ReplayRollState state = new ReplayRollState(pin.metadata(), warmupBars, loaded);
    for (RootSeed seed : state.bootstrapSeeds(range.start())) {
      revocations.requireReadable(id);
      sink.onReset(seed);
    }
    Map<Instant, List<SnapshotBar>> groups = new TreeMap<>();
    for (SnapshotBar bar : loaded) {
      if (bar.availability().isAfter(range.start()) && !bar.availability().isAfter(range.end())) {
        groups.computeIfAbsent(bar.availability(), unused -> new ArrayList<>()).add(bar);
      }
    }
    Comparator<SnapshotBar> barOrder =
        Comparator.comparing((SnapshotBar bar) -> bar.eligibility().root())
            .thenComparing(SnapshotBar::contractId)
            .thenComparingInt(bar -> bar.frame().ordinal())
            .thenComparing(SnapshotBar::start);
    groups.values().forEach(bars -> bars.sort(barOrder));
    Map<Instant, List<RollDecision>> rolls = new TreeMap<>();
    for (RollDecision decision : pin.metadata().rollDecisions()) {
      if (decision.effectiveTime().isAfter(range.start())
          && !decision.effectiveTime().isAfter(range.end())) {
        rolls.computeIfAbsent(decision.effectiveTime(), unused -> new ArrayList<>()).add(decision);
      }
    }
    rolls
        .values()
        .forEach(decisions ->
            decisions.sort(
                Comparator.comparing(RollDecision::root)
                    .thenComparing(decision -> decision.effectiveTime())));
    Set<Instant> watermarks = new TreeSet<>();
    watermarks.addAll(groups.keySet());
    watermarks.addAll(rolls.keySet());
    for (Instant watermark : watermarks) {
      for (RollDecision decision : rolls.getOrDefault(watermark, List.of())) {
        revocations.requireReadable(id);
        sink.onRoll(decision);
        RootSeed seed = state.applyRoll(decision, watermark);
        if (seed != null) {
          revocations.requireReadable(id);
          sink.onReset(seed);
        }
      }
      List<SnapshotBar> groupBars = groups.getOrDefault(watermark, List.of());
      if (groupBars.isEmpty()) {
        continue;
      }
      revocations.requireReadable(id);
      sink.onSnapshot(new ResearchSnapshot(watermark, watermark, groupBars));
      if (!warmupBars.isEmpty()) {
        var strict = state.strictInputs(watermark);
        revocations.requireReadable(id);
        sink.onStrict(watermark, strict);
      }
    }
  }
}
