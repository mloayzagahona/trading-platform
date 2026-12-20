package com.melg.trading.analysis.replay;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.SnapshotBar;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Frozen analysis state for strict causal inputs, isolated by root and contract. */
public final class ResearchAnalysis {
  public record Rule(int warmupBars, int smaPeriod) {
    public Rule {
      if (smaPeriod <= 0 || warmupBars < smaPeriod - 1) {
        throw new IllegalArgumentException("invalid analysis rule");
      }
    }
  }

  public record Sample(int index, BigDecimal sma) {
    public Sample {
      if (index < 0) {
        throw new IllegalArgumentException("index must not be negative");
      }
      Objects.requireNonNull(sma, "sma");
    }
  }

  public record Value(
      String root,
      Optional<String> contractId,
      MarketFrame frame,
      Instant asOf,
      Optional<Sample> sample) {
    public Value {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(frame, "frame");
      Objects.requireNonNull(asOf, "asOf");
      Objects.requireNonNull(sample, "sample");
    }
  }

  private final Map<MarketFrame, Rule> rules;
  private final Map<SeriesKey, ClosedTa4jSeries> series = new HashMap<>();
  private final Map<SeriesKey, Key> lastKeys = new HashMap<>();
  private final Map<String, Optional<String>> activeContracts = new HashMap<>();

  public ResearchAnalysis(Map<MarketFrame, Rule> rules) {
    this.rules = Map.copyOf(Objects.requireNonNull(rules, "rules"));
  }

  public void reset(RootSeed seed) {
    Objects.requireNonNull(seed, "seed");
    series.keySet().removeIf(key -> key.root().equals(seed.root()));
    lastKeys.keySet().removeIf(key -> key.root().equals(seed.root()));
    activeContracts.put(seed.root(), seed.contractId());
    if (seed.contractId().isEmpty()) {
      return;
    }
    String contract = seed.contractId().get();
    for (SnapshotBar bar : seed.bars()) {
      if (!rules.containsKey(bar.frame()) || !contract.equals(bar.contractId())) {
        continue;
      }
      SeriesKey key = new SeriesKey(seed.root(), contract, bar.frame());
      ClosedTa4jSeries target =
          series.computeIfAbsent(key, unused -> new ClosedTa4jSeries(contract, bar.frame()));
      target.seed(bar, seed.asOf());
      lastKeys.put(key, bar.key());
    }
  }

  public List<Value> accept(Instant asOf, List<StrictInput> inputs) {
    Objects.requireNonNull(asOf, "asOf");
    List<Value> values = new ArrayList<>();
    for (StrictInput input : inputs) {
      Rule rule = rules.get(input.frame());
      if (rule == null) {
        continue;
      }
      Optional<String> contractId =
          input
              .bar()
              .map(SnapshotBar::contractId)
              .or(() -> activeContracts.getOrDefault(input.root(), Optional.empty()));
      Optional<Sample> sample = Optional.empty();
      if (input.bar().isPresent()) {
        SnapshotBar bar = input.bar().get();
        SeriesKey key = new SeriesKey(input.root(), bar.contractId(), bar.frame());
        ClosedTa4jSeries target =
            series.computeIfAbsent(
                key, unused -> new ClosedTa4jSeries(bar.contractId(), bar.frame()));
        int index;
        if (!bar.key().equals(lastKeys.get(key))) {
          index = target.append(bar, asOf);
          lastKeys.put(key, bar.key());
        } else {
          index = target.count() - 1;
        }
        if (index >= rule.warmupBars() && index >= rule.smaPeriod() - 1) {
          sample = Optional.of(new Sample(index, target.averageClose(rule.smaPeriod(), index)));
        }
      }
      values.add(new Value(input.root(), contractId, input.frame(), asOf, sample));
    }
    return List.copyOf(values);
  }

  private record SeriesKey(String root, String contract, MarketFrame frame) {}
}
