package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Deterministic callback contract for merged research replay events. */
public interface ResearchReplaySink {
  void onRoll(RollDecision roll);

  void onReset(RootSeed seed);

  void onSnapshot(ResearchSnapshot group);

  void onStrict(Instant asOf, List<StrictInput> inputs);

  record RootSeed(String root, Optional<String> contractId, Instant asOf, List<SnapshotBar> bars) {
    public RootSeed {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(asOf, "asOf");
      bars = List.copyOf(Objects.requireNonNull(bars, "bars"));
    }
  }

  record StrictInput(String root, MarketFrame frame, Optional<SnapshotBar> bar) {
    public StrictInput {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(frame, "frame");
      Objects.requireNonNull(bar, "bar");
    }
  }
}
