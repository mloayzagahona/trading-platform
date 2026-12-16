package com.melg.trading.core.analysis;

import java.util.Objects;
import java.util.Set;

/** Identity, compatibility, and capability declarations for an analysis provider. */
public record AnalysisProviderDescriptor(
    String providerId,
    String providerVersion,
    String apiVersion,
    Set<CapabilityId> providedCapabilities,
    Set<CapabilityId> requiredCapabilities) {
  public AnalysisProviderDescriptor {
    requireNonblank(providerId, "providerId");
    requireNonblank(providerVersion, "providerVersion");
    requireNonblank(apiVersion, "apiVersion");
    providedCapabilities = Set.copyOf(providedCapabilities);
    requiredCapabilities = Set.copyOf(requiredCapabilities);
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
