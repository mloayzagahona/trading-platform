package com.melg.trading.backtesting;

import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotMetadata;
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

/** Owns root bindings and chooses seed history and causal strict inputs. */
final class ReplayRollState {
  private final List<MarketFrame> configuredFrames;
  private final List<String> roots;
  private final Map<String, List<RollDecision>> decisionsByRoot;
  private final ReplayPriceSelection prices;
  private final Map<String, Binding> active = new HashMap<>();

  ReplayRollState(
      SnapshotMetadata metadata, Map<MarketFrame, Integer> warmupBars, List<SnapshotBar> bars) {
    Objects.requireNonNull(metadata, "metadata");
    Map<MarketFrame, Integer> configuredWarmup =
        Map.copyOf(Objects.requireNonNull(warmupBars, "warmupBars"));
    this.configuredFrames =
        configuredWarmup.keySet().stream()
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
    this.prices = new ReplayPriceSelection(metadata, configuredWarmup, bars);
  }

  List<RootSeed> bootstrapSeeds(Instant start) {
    List<RootSeed> seeds = new ArrayList<>();
    for (String root : roots) {
      Binding binding = activeAtStart(root, start);
      if (binding != null) {
        active.put(root, binding);
        seeds.add(
            prices.seed(root, selected(binding), start, bar -> !bar.availability().isAfter(start)));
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
    return prices.seed(
        decision.root(), selected(next), watermark, bar -> bar.availability().isBefore(watermark));
  }

  List<StrictInput> strictInputs(Instant watermark) {
    List<StrictInput> inputs = new ArrayList<>();
    for (String root : roots) {
      Binding binding = active.get(root);
      Optional<String> selected = selected(binding);
      for (MarketFrame frame : configuredFrames) {
        inputs.add(
            new StrictInput(root, frame, prices.strictBar(root, selected, frame, watermark)));
      }
    }
    return List.copyOf(inputs);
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
