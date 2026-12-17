package com.melg.trading.analysis.execution;

import com.melg.trading.analysis.registry.AnalysisPlan;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.analysis.Readiness;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Per-run, synchronous analysis execution. */
public final class AnalysisConsumer {
  private final List<ProviderInstance> providers;
  private Instant lastWatermark;

  public AnalysisConsumer(AnalysisPlan plan) {
    providers =
        plan.providers().stream()
            .map(factory -> new ProviderInstance(factory.descriptor(), factory.createInstance()))
            .toList();
  }

  public List<AnalysisResult> onSnapshot(MarketSnapshot snapshot) {
    return process(snapshot).results();
  }

  /** Processes a snapshot once, returning the complete numeric and typed-evidence batch. */
  public AnalysisBatch process(MarketSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    if (lastWatermark != null && !snapshot.watermark().isAfter(lastWatermark)) {
      throw new IllegalArgumentException("snapshot watermark must increase");
    }
    lastWatermark = snapshot.watermark();
    Map<CapabilityId, AnalysisResult> available = new HashMap<>();
    List<AnalysisResult> ordered = new ArrayList<>();
    List<EvidenceResult> evidence = new ArrayList<>();
    for (ProviderInstance provider : providers) {
      Map<CapabilityId, AnalysisResult> inputs = new HashMap<>();
      for (CapabilityId id : provider.descriptor().requiredCapabilities()) {
        inputs.put(id, Objects.requireNonNull(available.get(id), "missing required result " + id));
      }
      try {
        Map<CapabilityId, AnalysisResult> readOnlyInputs = Map.copyOf(inputs);
        List<AnalysisResult> results =
            List.copyOf(provider.instance().onSnapshot(snapshot, readOnlyInputs));
        validate(provider.descriptor(), snapshot, inputs, results);
        List<EvidenceResult> providerEvidence =
            List.copyOf(provider.instance().evidenceOnSnapshot(snapshot, readOnlyInputs));
        validateEvidence(provider.descriptor(), snapshot, results, providerEvidence);
        results.stream()
            .sorted(java.util.Comparator.comparing(result -> result.capabilityId().value()))
            .forEach(result -> {
              available.put(result.capabilityId(), result);
              ordered.add(result);
            });
        evidence.addAll(providerEvidence);
      } catch (RuntimeException failure) {
        throw new IllegalStateException(
            "analysis provider="
                + provider.descriptor().providerId()
                + " capabilities="
                + provider.descriptor().providedCapabilities().stream()
                    .map(CapabilityId::value)
                    .sorted()
                    .toList()
                + " watermark="
                + snapshot.watermark(),
            failure);
      }
    }
    return new AnalysisBatch(snapshot, List.copyOf(ordered), List.copyOf(evidence));
  }

  private static void validate(
      AnalysisProviderDescriptor descriptor,
      MarketSnapshot snapshot,
      Map<CapabilityId, AnalysisResult> inputs,
      List<AnalysisResult> results) {
    var seen = new java.util.HashSet<CapabilityId>();
    for (AnalysisResult result : results) {
      if (!seen.add(result.capabilityId())
          || !descriptor.providedCapabilities().contains(result.capabilityId())
          || !snapshot.watermark().equals(result.watermark())
          || !result.availableAt().equals(snapshot.publishedAt())) {
        throw new IllegalArgumentException("invalid analysis result " + result.capabilityId());
      }
      for (AnalysisResult input : inputs.values()) {
        if (result.availableAt().isBefore(input.availableAt())
            || (input.readiness() == Readiness.NOT_READY
                && result.readiness() == Readiness.READY)) {
          throw new IllegalArgumentException("invalid causal availability or readiness");
        }
      }
    }
    if (!seen.equals(descriptor.providedCapabilities())) {
      throw new IllegalArgumentException("missing declared capability results");
    }
  }

  private static void validateEvidence(
      AnalysisProviderDescriptor descriptor,
      MarketSnapshot snapshot,
      List<AnalysisResult> results,
      List<EvidenceResult> evidence) {
    for (EvidenceResult item : evidence) {
      if (!descriptor.providedCapabilities().contains(item.capabilityId())
          || !snapshot.watermark().equals(item.watermark())
          || item.availableAt().isAfter(snapshot.publishedAt())) {
        throw new IllegalArgumentException("invalid evidence result " + item.evidenceId());
      }
      AnalysisResult matching =
          results.stream()
              .filter(result -> result.capabilityId().equals(item.capabilityId()))
              .findFirst()
              .orElseThrow(() -> new IllegalArgumentException("evidence capability not returned"));
      if (matching.readiness() != Readiness.READY) {
        throw new IllegalArgumentException("evidence requires a READY capability result");
      }
    }
  }

  private record ProviderInstance(
      AnalysisProviderDescriptor descriptor, AnalysisInstance instance) {
    private ProviderInstance {
      Objects.requireNonNull(descriptor, "descriptor");
      Objects.requireNonNull(instance, "instance");
    }
  }
}
