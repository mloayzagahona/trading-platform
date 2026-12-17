package com.melg.trading.core.backtesting;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Version, profile, binding, and digest metadata copied into a P4 run manifest. */
public record RunProvenance(
    List<String> enabledProfileIds,
    List<String> strategyApiVersions,
    List<String> providerApiVersions,
    Map<String, String> capabilityBindings,
    String softwareVersion) {
  public RunProvenance {
    enabledProfileIds = copyStrings(enabledProfileIds, "enabledProfileIds");
    strategyApiVersions = copyStrings(strategyApiVersions, "strategyApiVersions");
    providerApiVersions = copyStrings(providerApiVersions, "providerApiVersions");
    Objects.requireNonNull(capabilityBindings, "capabilityBindings");
    var sorted = new TreeMap<String, String>();
    capabilityBindings.forEach((key, value) -> {
      if (key == null || key.isBlank() || value == null || value.isBlank()) {
        throw new IllegalArgumentException("capabilityBindings must not contain blank entries");
      }
      sorted.put(key, value);
    });
    capabilityBindings = Collections.unmodifiableMap(sorted);
    Objects.requireNonNull(softwareVersion, "softwareVersion");
    if (softwareVersion.isBlank()) {
      throw new IllegalArgumentException("softwareVersion must not be blank");
    }
  }

  private static List<String> copyStrings(List<String> values, String name) {
    Objects.requireNonNull(values, name);
    for (String value : values) {
      Objects.requireNonNull(value, name);
      if (value.isBlank()) {
        throw new IllegalArgumentException(name + " must not contain blank entries");
      }
    }
    return List.copyOf(values);
  }
}
