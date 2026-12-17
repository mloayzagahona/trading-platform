package com.melg.trading.strategies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StrategyPlanValidatorTest {
  private static final CapabilityId CAP = new CapabilityId("ttfm.bias");

  @Test
  void acceptsEnabledProfilesInDeterministicOrderAndProjectsBindings() {
    var b = factory("b-profile", "1", 2, Set.of());
    var a = factory("a-profile", "1", 1, Set.of(CAP));
    var provider = provider("ttfm-detector", Set.of(CAP));
    var plan =
        new StrategyPlanValidator()
            .validate(List.of(b, a), List.of("b-profile", "a-profile"), List.of(provider));
    assertEquals(
        List.of("a-profile", "b-profile"),
        plan.strategies().stream().map(s -> s.descriptor().profileId()).toList());
    assertEquals(java.util.Map.of("ttfm.bias", "ttfm-detector"), plan.capabilityBindings());
    assertEquals(List.of("1"), plan.strategyApiVersions());
    assertEquals(List.of(AnalysisApi.CURRENT), plan.providerApiVersions());
    assertTrue(plan.composed());
    var reversed =
        new StrategyPlanValidator()
            .validate(List.of(a, b), List.of("a-profile", "b-profile"), List.of(provider));
    assertEquals(
        plan.strategies().stream().map(s -> s.descriptor().profileId()).toList(),
        reversed.strategies().stream().map(s -> s.descriptor().profileId()).toList());
  }

  @Test
  void disabledProfilesImposeNoBindingAndAreNotIncluded() {
    var enabled = factory("enabled", "1", 1, Set.of());
    var disabled = factory("disabled", "1", 1, Set.of(new CapabilityId("missing")));
    var plan =
        new StrategyPlanValidator()
            .validate(List.of(enabled, disabled), List.of("enabled"), List.of());
    assertEquals(1, plan.strategies().size());
    assertEquals("enabled", plan.strategies().getFirst().descriptor().profileId());
    assertTrue(plan.capabilityBindings().isEmpty());
  }

  @Test
  void rejectsInvalidIdentityCompatibilityEnabledIdsAndBindings() {
    var one = factory("one", "1", 1, Set.of());
    assertRejected(
        "duplicate strategy profile ID",
        List.of(one, factory("one", "1", 1, Set.of())),
        List.of(),
        List.of());
    assertRejected(
        "incompatible strategy API version",
        List.of(factory("bad", "1", 1, Set.of(), "old")),
        List.of(),
        List.of());
    assertRejected("unknown enabled strategy profile", List.of(one), List.of("unknown"), List.of());
    assertRejected(
        "duplicate enabled strategy profile ID", List.of(one), List.of("one", "one"), List.of());
    assertRejected(
        "missing required analysis capability",
        List.of(factory("needs", "1", 1, Set.of(CAP))),
        List.of("needs"),
        List.of());
    var provider1 = provider("p1", Set.of(CAP));
    var provider2 = provider("p2", Set.of(CAP));
    assertRejected(
        "ambiguous analysis capability",
        List.of(factory("needs", "1", 1, Set.of(CAP))),
        List.of("needs"),
        List.of(provider1, provider2));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StrategyProfileDescriptor("p", "1", StrategyApi.CURRENT, -1, Set.of()));
  }

  private static void assertRejected(
      String message,
      List<StrategyProviderFactory> factories,
      List<String> enabled,
      List<AnalysisProviderDescriptor> providers) {
    var failure =
        assertThrows(
            IllegalArgumentException.class,
            () -> new StrategyPlanValidator().validate(factories, enabled, providers));
    assertTrue(failure.getMessage().contains(message), failure::getMessage);
  }

  private static StrategyProviderFactory factory(
      String id, String version, int priority, Set<CapabilityId> required) {
    return factory(id, version, priority, required, StrategyApi.CURRENT);
  }

  private static StrategyProviderFactory factory(
      String id, String version, int priority, Set<CapabilityId> required, String api) {
    var descriptor = new StrategyProfileDescriptor(id, version, api, priority, required);
    return new StrategyProviderFactory() {
      @Override
      public StrategyProfileDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public StrategyInstance createInstance() {
        return input -> StrategyOutcome.empty();
      }
    };
  }

  private static AnalysisProviderDescriptor provider(String id, Set<CapabilityId> provided) {
    return new AnalysisProviderDescriptor(id, "1", AnalysisApi.CURRENT, provided, Set.of());
  }
}
