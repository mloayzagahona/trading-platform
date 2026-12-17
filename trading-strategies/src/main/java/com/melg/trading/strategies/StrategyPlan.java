package com.melg.trading.strategies;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable resolved strategy plan with core-typed capability bindings. */
public record StrategyPlan(
    List<EnabledStrategy> strategies,
    Map<String, String> capabilityBindings,
    List<String> strategyApiVersions,
    List<String> providerApiVersions) {
  public StrategyPlan {
    Objects.requireNonNull(strategies, "strategies");
    Objects.requireNonNull(capabilityBindings, "capabilityBindings");
    Objects.requireNonNull(strategyApiVersions, "strategyApiVersions");
    Objects.requireNonNull(providerApiVersions, "providerApiVersions");
    strategies = List.copyOf(strategies);
    capabilityBindings = Map.copyOf(capabilityBindings);
    strategyApiVersions = List.copyOf(strategyApiVersions);
    providerApiVersions = List.copyOf(providerApiVersions);
  }

  public static StrategyPlan empty() {
    return new StrategyPlan(List.of(), Map.of(), List.of(), List.of());
  }

  public boolean composed() {
    return !strategies.isEmpty() || !providerApiVersions.isEmpty();
  }
}
