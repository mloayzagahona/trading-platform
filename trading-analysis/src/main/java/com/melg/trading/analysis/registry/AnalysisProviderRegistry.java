package com.melg.trading.analysis.registry;

import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.CapabilityId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/** Registry validating provider identities and analysis SPI compatibility. */
public final class AnalysisProviderRegistry {
  private final List<AnalysisProviderFactory> factories;

  public AnalysisProviderRegistry(List<AnalysisProviderFactory> factories) {
    this.factories = List.copyOf(factories);
    Set<String> ids = new HashSet<>();
    for (AnalysisProviderFactory factory : this.factories) {
      AnalysisProviderDescriptor descriptor =
          Objects.requireNonNull(factory.descriptor(), "descriptor");
      if (!ids.add(descriptor.providerId())) {
        throw new IllegalArgumentException("duplicate provider ID: " + descriptor.providerId());
      }
      if (!AnalysisApi.CURRENT.equals(descriptor.apiVersion())) {
        throw new IllegalArgumentException(
            "incompatible analysis API version for provider "
                + descriptor.providerId()
                + ": expected "
                + AnalysisApi.CURRENT
                + ", found "
                + descriptor.apiVersion());
      }
    }
  }

  public List<AnalysisProviderFactory> factories() {
    return factories;
  }

  /** Binds each required capability to exactly one registered producer. */
  public Map<CapabilityId, AnalysisProviderFactory> bind(Set<CapabilityId> required) {
    Map<CapabilityId, AnalysisProviderFactory> bindings = new HashMap<>();
    for (CapabilityId capability :
        required.stream().sorted(java.util.Comparator.comparing(CapabilityId::value)).toList()) {
      List<AnalysisProviderFactory> candidates =
          factories.stream()
              .filter(factory -> factory.descriptor().providedCapabilities().contains(capability))
              .sorted(java.util.Comparator.comparing(factory -> factory.descriptor().providerId()))
              .toList();
      if (candidates.isEmpty()) {
        throw new IllegalArgumentException("missing required capability: " + capability.value());
      }
      if (candidates.size() > 1) {
        throw new IllegalArgumentException(
            "ambiguous capability "
                + capability.value()
                + ": "
                + candidates.stream().map(factory -> factory.descriptor().providerId()).toList());
      }
      bindings.put(capability, candidates.getFirst());
    }
    return Map.copyOf(bindings);
  }

  /** Resolves all registered providers into stable dependency order. */
  public AnalysisPlan resolve() {
    Set<CapabilityId> required = new HashSet<>();
    factories.forEach(factory -> required.addAll(factory.descriptor().requiredCapabilities()));
    Map<CapabilityId, AnalysisProviderFactory> bindings = bind(required);
    Map<String, AnalysisProviderFactory> byId = new HashMap<>();
    Map<String, Set<String>> dependencies = new HashMap<>();
    for (AnalysisProviderFactory factory : factories) {
      String id = factory.descriptor().providerId();
      byId.put(id, factory);
      Set<String> deps = new HashSet<>();
      for (CapabilityId capability : factory.descriptor().requiredCapabilities()) {
        deps.add(bindings.get(capability).descriptor().providerId());
      }
      dependencies.put(id, deps);
    }
    PriorityQueue<String> ready = new PriorityQueue<>();
    dependencies.forEach((id, deps) -> {
      if (deps.isEmpty()) {
        ready.add(id);
      }
    });
    List<AnalysisProviderFactory> ordered = new java.util.ArrayList<>();
    while (!ready.isEmpty()) {
      String id = ready.remove();
      ordered.add(byId.get(id));
      dependencies.forEach((dependent, deps) -> {
        if (deps.remove(id) && deps.isEmpty()) {
          ready.add(dependent);
        }
      });
    }
    if (ordered.size() != factories.size()) {
      List<String> cycleProviders =
          dependencies.entrySet().stream()
              .filter(entry -> !entry.getValue().isEmpty())
              .map(Map.Entry::getKey)
              .sorted()
              .toList();
      throw new IllegalArgumentException(
          "dependency cycle involving providers "
              + cycleProviders
              + " and capabilities "
              + required.stream().map(CapabilityId::value).sorted().toList());
    }
    return new AnalysisPlan(ordered);
  }
}
