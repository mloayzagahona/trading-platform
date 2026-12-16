package com.melg.trading.analysis.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.CapabilityId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnalysisProviderRegistryTest {
  @Test
  void acceptsCompatibleProvidersWithDescriptiveVersions() {
    var provider = provider("example", "release", AnalysisApi.CURRENT);
    assertEquals(List.of(provider), new AnalysisProviderRegistry(List.of(provider)).factories());
  }

  @Test
  void rejectsDuplicateProviderIds() {
    var provider = provider("example", "1", AnalysisApi.CURRENT);
    var error =
        assertThrows(
            IllegalArgumentException.class,
            () -> new AnalysisProviderRegistry(List.of(provider, provider)));
    assertTrue(error.getMessage().contains("duplicate"));
    assertTrue(error.getMessage().contains("example"));
  }

  @Test
  void rejectsIncompatibleApi() {
    var error =
        assertThrows(
            IllegalArgumentException.class,
            () -> new AnalysisProviderRegistry(List.of(provider("example", "1", "other"))));
    assertTrue(error.getMessage().contains("incompatible"));
    assertTrue(error.getMessage().contains("example"));
  }

  @Test
  void rejectsBlankIdentityAtDescriptorBoundary() {
    assertThrows(IllegalArgumentException.class, () -> provider(" ", "1", AnalysisApi.CURRENT));
  }

  @Test
  void bindsExactlyOneProducer() {
    var producer = provider("one", "1", AnalysisApi.CURRENT);
    var output = new CapabilityId("output");
    assertEquals(
        producer, new AnalysisProviderRegistry(List.of(producer)).bind(Set.of(output)).get(output));
  }

  @Test
  void rejectsMissingOrAmbiguousBindings() {
    var output = new CapabilityId("output");
    var missing =
        assertThrows(
            IllegalArgumentException.class,
            () -> new AnalysisProviderRegistry(List.of()).bind(Set.of(output)));
    assertTrue(missing.getMessage().contains("output"));
    var one = provider("one", "1", AnalysisApi.CURRENT);
    var two = provider("two", "1", AnalysisApi.CURRENT);
    var ambiguous =
        assertThrows(
            IllegalArgumentException.class,
            () -> new AnalysisProviderRegistry(List.of(two, one)).bind(Set.of(output)));
    assertTrue(ambiguous.getMessage().contains("output"));
    assertTrue(ambiguous.getMessage().contains("one"));
    assertTrue(ambiguous.getMessage().contains("two"));
  }

  @Test
  void resolvesDependenciesAndStableOrder() {
    var a = graphProvider("a", "a-out", Set.of());
    var b = graphProvider("b", "b-out", Set.of(new CapabilityId("a-out")));
    var c = graphProvider("c", "c-out", Set.of());
    var expected = List.of(a, b, c);
    assertEquals(expected, new AnalysisProviderRegistry(List.of(c, b, a)).resolve().providers());
    assertEquals(expected, new AnalysisProviderRegistry(List.of(a, b, c)).resolve().providers());
    assertThrows(
        UnsupportedOperationException.class,
        () -> new AnalysisProviderRegistry(List.of(a)).resolve().providers().clear());
  }

  @Test
  void rejectsCycleWithCapabilities() {
    var a = graphProvider("a", "a-out", Set.of(new CapabilityId("b-out")));
    var b = graphProvider("b", "b-out", Set.of(new CapabilityId("a-out")));
    var error =
        assertThrows(
            IllegalArgumentException.class,
            () -> new AnalysisProviderRegistry(List.of(a, b)).resolve());
    assertTrue(error.getMessage().contains("cycle"));
    assertTrue(error.getMessage().contains("a-out"));
    assertTrue(error.getMessage().contains("b-out"));
  }

  private static AnalysisProviderFactory graphProvider(
      String id, String output, Set<CapabilityId> required) {
    var descriptor =
        new AnalysisProviderDescriptor(
            id, "1", AnalysisApi.CURRENT, Set.of(new CapabilityId(output)), required);
    return new AnalysisProviderFactory() {
      @Override
      public AnalysisProviderDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public AnalysisInstance createInstance() {
        return (snapshot, inputs) -> List.of();
      }
    };
  }

  private static AnalysisProviderFactory provider(String id, String version, String api) {
    var descriptor =
        new AnalysisProviderDescriptor(
            id, version, api, Set.of(new CapabilityId("output")), Set.of());
    return new AnalysisProviderFactory() {
      @Override
      public AnalysisProviderDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public AnalysisInstance createInstance() {
        return (snapshot, inputs) -> List.of();
      }
    };
  }
}
