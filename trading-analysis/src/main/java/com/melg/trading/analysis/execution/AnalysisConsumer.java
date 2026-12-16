package com.melg.trading.analysis.execution;

import com.melg.trading.analysis.registry.AnalysisPlan;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.analysis.CapabilityId;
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
  private final AnalysisResultListener resultListener;
  private Instant lastWatermark;

  public AnalysisConsumer(AnalysisPlan plan, AnalysisResultListener resultListener) {
    this.resultListener = Objects.requireNonNull(resultListener, "resultListener");
    providers =
        plan.providers().stream()
            .map(factory -> new ProviderInstance(factory.descriptor(), factory.createInstance()))
            .toList();
  }

  public List<AnalysisResult> onSnapshot(MarketSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    if (lastWatermark != null && !snapshot.watermark().isAfter(lastWatermark)) {
      throw new IllegalArgumentException("snapshot watermark must increase");
    }
    lastWatermark = snapshot.watermark();
    Map<CapabilityId, AnalysisResult> available = new HashMap<>();
    List<AnalysisResult> ordered = new ArrayList<>();
    for (ProviderInstance provider : providers) {
      Map<CapabilityId, AnalysisResult> inputs = new HashMap<>();
      for (CapabilityId id : provider.descriptor().requiredCapabilities()) {
        inputs.put(id, Objects.requireNonNull(available.get(id), "missing required result " + id));
      }
      try {
        List<AnalysisResult> results =
            List.copyOf(provider.instance().onSnapshot(snapshot, Map.copyOf(inputs)));
        validate(provider.descriptor(), snapshot, inputs, results);
        results.stream()
            .sorted(java.util.Comparator.comparing(result -> result.capabilityId().value()))
            .forEach(result -> {
              available.put(result.capabilityId(), result);
              ordered.add(result);
            });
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
    List<AnalysisResult> results = List.copyOf(ordered);
    resultListener.onResults(snapshot, results);
    return results;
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

  private record ProviderInstance(
      AnalysisProviderDescriptor descriptor, AnalysisInstance instance) {
    private ProviderInstance {
      Objects.requireNonNull(descriptor, "descriptor");
      Objects.requireNonNull(instance, "instance");
    }
  }
}
