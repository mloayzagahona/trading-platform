package com.melg.trading.strategies;

import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Plan-time validation of enabled strategy profiles against core-typed analysis descriptors. */
public final class StrategyPlanValidator {
  public StrategyPlan validate(
      List<StrategyProviderFactory> factories,
      List<String> enabledProfileIds,
      List<AnalysisProviderDescriptor> analysisProviders) {
    Objects.requireNonNull(factories, "factories");
    Objects.requireNonNull(enabledProfileIds, "enabledProfileIds");
    Objects.requireNonNull(analysisProviders, "analysisProviders");

    var byId = new TreeMap<String, StrategyProviderFactory>();
    for (StrategyProviderFactory factory : factories) {
      StrategyProfileDescriptor descriptor =
          Objects.requireNonNull(factory.descriptor(), "descriptor");
      if (!byId.containsKey(descriptor.profileId())) {
        byId.put(descriptor.profileId(), factory);
      } else {
        throw new IllegalArgumentException(
            "duplicate strategy profile ID: " + descriptor.profileId());
      }
      if (!StrategyApi.CURRENT.equals(descriptor.apiVersion())) {
        throw new IllegalArgumentException(
            "incompatible strategy API version for profile "
                + descriptor.profileId()
                + ": expected "
                + StrategyApi.CURRENT
                + ", found "
                + descriptor.apiVersion());
      }
    }

    var enabled = new TreeSet<String>();
    for (String id : enabledProfileIds) {
      if (id == null || id.isBlank()) {
        throw new IllegalArgumentException("enabled profile ID must not be blank");
      }
      if (!enabled.add(id)) {
        throw new IllegalArgumentException("duplicate enabled strategy profile ID: " + id);
      }
      if (!byId.containsKey(id)) {
        throw new IllegalArgumentException("unknown enabled strategy profile: " + id);
      }
    }

    Map<CapabilityId, List<AnalysisProviderDescriptor>> producers =
        new TreeMap<>(java.util.Comparator.comparing(CapabilityId::value));
    for (AnalysisProviderDescriptor provider : analysisProviders) {
      Objects.requireNonNull(provider, "analysis provider");
      for (CapabilityId capability : provider.providedCapabilities()) {
        producers.computeIfAbsent(capability, ignored -> new ArrayList<>()).add(provider);
      }
    }

    var bindings = new TreeMap<String, String>();
    var strategies = new ArrayList<EnabledStrategy>();
    var strategyApiVersions = new TreeSet<String>();
    for (String id : enabled) {
      StrategyProviderFactory factory = byId.get(id);
      StrategyProfileDescriptor descriptor = factory.descriptor();
      strategies.add(new EnabledStrategy(descriptor, factory));
      strategyApiVersions.add(descriptor.apiVersion());
      for (CapabilityId capability :
          descriptor.requiredCapabilities().stream()
              .sorted(java.util.Comparator.comparing(CapabilityId::value))
              .toList()) {
        List<AnalysisProviderDescriptor> candidates = producers.getOrDefault(capability, List.of());
        if (candidates.isEmpty()) {
          throw new IllegalArgumentException(
              "missing required analysis capability: "
                  + capability.value()
                  + " for profile "
                  + descriptor.profileId());
        }
        if (candidates.size() > 1) {
          throw new IllegalArgumentException(
              "ambiguous analysis capability "
                  + capability.value()
                  + ": "
                  + candidates.stream()
                      .map(AnalysisProviderDescriptor::providerId)
                      .sorted()
                      .toList()
                  + " for profile "
                  + descriptor.profileId());
        }
        bindings.put(capability.value(), candidates.getFirst().providerId());
      }
    }

    var providerVersions = new TreeSet<String>();
    for (AnalysisProviderDescriptor provider : analysisProviders) {
      providerVersions.add(provider.apiVersion());
    }
    return new StrategyPlan(
        List.copyOf(strategies),
        bindings,
        List.copyOf(strategyApiVersions),
        List.copyOf(providerVersions));
  }

  /** Convenience overload for callers that already hold a set of enabled IDs. */
  public StrategyPlan validate(
      List<StrategyProviderFactory> factories,
      Set<String> enabledProfileIds,
      List<AnalysisProviderDescriptor> analysisProviders) {
    return validate(factories, enabledProfileIds.stream().sorted().toList(), analysisProviders);
  }
}
