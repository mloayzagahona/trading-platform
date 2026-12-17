package com.melg.trading.core.strategy;

import com.melg.trading.core.analysis.CapabilityId;
import java.util.Objects;
import java.util.Set;

/** Identity, compatibility, priority, and capability declarations for a strategy profile. */
public record StrategyProfileDescriptor(
    String profileId,
    String providerVersion,
    String apiVersion,
    int priority,
    Set<CapabilityId> requiredCapabilities) {
  public StrategyProfileDescriptor {
    requireNonblank(profileId, "profileId");
    requireNonblank(providerVersion, "providerVersion");
    requireNonblank(apiVersion, "apiVersion");
    if (priority < 0) {
      throw new IllegalArgumentException("priority must not be negative: " + priority);
    }
    Objects.requireNonNull(requiredCapabilities, "requiredCapabilities");
    requiredCapabilities = Set.copyOf(requiredCapabilities);
  }

  private static void requireNonblank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
