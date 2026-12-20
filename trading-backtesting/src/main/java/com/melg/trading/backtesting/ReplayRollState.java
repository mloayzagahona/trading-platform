package com.melg.trading.backtesting;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/** Owns root bindings and chooses seed history and causal strict inputs. */
final class ReplayRollState {
  private final Map<MarketFrame, Integer> warmupBars;
  private final List<MarketFrame> configuredFrames;
  private final List<String> roots;
  private final Map<String, List<RollDecision>> decisionsByRoot;
  private final Map<Key, SnapshotBar> barsByKey;
  private final Map<String, List<BucketSummary>> definitionsByRoot = new HashMap<>();
  private final Map<String, Binding> active = new HashMap<>();

  ReplayRollState(
      SnapshotMetadata metadata, Map<MarketFrame, Integer> warmupBars, List<SnapshotBar> bars) {
    Objects.requireNonNull(metadata, "metadata");
    this.warmupBars = Map.copyOf(Objects.requireNonNull(warmupBars, "warmupBars"));
    this.configuredFrames =
        this.warmupBars.keySet().stream()
            .sorted(Comparator.comparingInt(MarketFrame::ordinal))
            .toList();
    this.decisionsByRoot = new LinkedHashMap<>();
    for (RollDecision decision : metadata.rollDecisions()) {
      decisionsByRoot.computeIfAbsent(decision.root(), unused -> new ArrayList<>()).add(decision);
    }
    for (List<RollDecision> decisions : decisionsByRoot.values()) {
      decisions.sort(Comparator.comparing(RollDecision::effectiveTime));
    }
    this.roots = roots(metadata, decisionsByRoot.keySet());
    this.barsByKey = new HashMap<>();
    for (SnapshotBar bar : bars) {
      barsByKey.put(bar.key(), bar);
    }
    List<BucketSummary> definitions = new ArrayList<>(metadata.definitions());
    definitions.addAll(metadata.m1Definitions());
    for (BucketSummary summary : definitions) {
      definitionsByRoot.computeIfAbsent(summary.root(), unused -> new ArrayList<>()).add(summary);
    }
  }

  List<RootSeed> bootstrapSeeds(Instant start) {
    List<RootSeed> seeds = new ArrayList<>();
    for (String root : roots) {
      Binding binding = activeAtStart(root, start);
      if (binding != null) {
        active.put(root, binding);
        seeds.add(seed(root, binding, start, bar -> !bar.availability().isAfter(start)));
      }
    }
    return seeds;
  }

  RootSeed applyRoll(RollDecision decision, Instant watermark) {
    Binding previous = active.get(decision.root());
    boolean changed =
        previous == null
            || previous.unavailable != decision.unavailable()
            || !Objects.equals(previous.contractId, decision.selectedContractId());
    Binding next =
        new Binding(
            decision.root(), decision.selectedContractId(), decision.unavailable(), decision);
    active.put(decision.root(), next);
    if (!changed) {
      return null;
    }
    return seed(decision.root(), next, watermark, bar -> bar.availability().isBefore(watermark));
  }

  List<StrictInput> strictInputs(Instant watermark) {
    List<StrictInput> inputs = new ArrayList<>();
    for (String root : roots) {
      Binding binding = active.get(root);
      Optional<String> selected = selected(binding);
      for (MarketFrame frame : configuredFrames) {
        inputs.add(new StrictInput(root, frame, strictBar(root, selected, frame, watermark)));
      }
    }
    return List.copyOf(inputs);
  }

  private Optional<SnapshotBar> strictBar(
      String root, Optional<String> selected, MarketFrame frame, Instant watermark) {
    if (selected.isEmpty()) {
      return Optional.empty();
    }
    String contract = selected.get();
    BucketSummary latest = latestDefinition(root, contract, frame, watermark);
    if (latest == null || !latest.hasCandle()) {
      return Optional.empty();
    }
    SnapshotBar bar = barsByKey.get(latest.key());
    if (bar == null
        || bar.availability().isAfter(watermark)
        || !bar.contractId().equals(contract)
        || bar.frame() != frame
        || bar.quality() != Quality.COMPLETE
        || !bar.eligibility().eligible()
        || !bar.eligibility().root().equals(root)) {
      return Optional.empty();
    }
    return Optional.of(bar);
  }

  private BucketSummary latestDefinition(
      String root, String contract, MarketFrame frame, Instant watermark) {
    BucketSummary latest = null;
    for (BucketSummary summary : definitionsByRoot.getOrDefault(root, List.of())) {
      if (!summary.key().contractId().equals(contract)
          || summary.key().frame() != frame
          || summary.actualEnd().isAfter(watermark)) {
        continue;
      }
      if (latest == null
          || summary.actualEnd().isAfter(latest.actualEnd())
          || (summary.actualEnd().equals(latest.actualEnd())
              && summary.key().start().isAfter(latest.key().start()))) {
        latest = summary;
      }
    }
    return latest;
  }

  private RootSeed seed(String root, Binding binding, Instant asOf, Predicate<SnapshotBar> cutoff) {
    Optional<String> selected = selected(binding);
    List<SnapshotBar> seeds = new ArrayList<>();
    if (selected.isPresent()) {
      String contract = selected.get();
      for (SnapshotBar bar : barsByKey.values()) {
        if (!bar.contractId().equals(contract)
            || !bar.eligibility().root().equals(root)
            || !warmupBars.containsKey(bar.frame())
            || !seedEligible(bar)
            || !cutoff.test(bar)) {
          continue;
        }
        seeds.add(bar);
      }
    }
    seeds.sort(
        Comparator.comparingInt((SnapshotBar bar) -> bar.frame().ordinal())
            .thenComparing(SnapshotBar::start));
    return new RootSeed(root, selected, asOf, seeds);
  }

  private static boolean seedEligible(SnapshotBar bar) {
    return bar.eligibility().eligible()
        || (bar.quality() == Quality.COMPLETE
            && "INACTIVE_CONTRACT".equals(bar.eligibility().reason()));
  }

  private Binding activeAtStart(String root, Instant start) {
    Binding binding = null;
    for (RollDecision decision : decisionsByRoot.getOrDefault(root, List.of())) {
      if (decision.effectiveTime().isAfter(start)) {
        continue;
      }
      binding = new Binding(root, decision.selectedContractId(), decision.unavailable(), decision);
    }
    return binding;
  }

  private static Optional<String> selected(Binding binding) {
    if (binding == null || binding.unavailable || binding.contractId == null) {
      return Optional.empty();
    }
    return Optional.of(binding.contractId);
  }

  private static List<String> roots(SnapshotMetadata metadata, Set<String> decisionRoots) {
    Set<String> roots = new TreeSet<>();
    metadata.contracts().forEach(contract -> roots.add(contract.root()));
    metadata.definitions().forEach(item -> roots.add(item.root()));
    metadata.m1Definitions().forEach(item -> roots.add(item.root()));
    roots.addAll(decisionRoots);
    return List.copyOf(roots);
  }

  private record Binding(
      String root, String contractId, boolean unavailable, RollDecision decision) {}
}
