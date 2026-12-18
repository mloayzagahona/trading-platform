package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.StrategyPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** Writes actual composed provider/profile descriptors for companion P6 provenance. */
class P6DescriptorInventoryTest {
  @TempDir Path results;

  @Test
  void writesInstalledDescriptorInventoryFromComposedContext() throws Exception {
    String[] args =
        Arrays.stream(P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z"))
            .map(arg -> {
              if (arg.startsWith("--trading.market-data.timeframes=")) {
                return "--trading.market-data.timeframes=1m,15m,1h,4h,1d,5m";
              }
              if (arg.startsWith("--trading.strategies.enabled-profile-ids=")) {
                return "--trading.strategies.enabled-profile-ids="
                    + P5CombinedReplayFixture.TTFM
                    + ","
                    + P5CombinedReplayFixture.JADECAP;
              }
              return arg;
            })
            .toArray(String[]::new);
    Map<String, Object> document = new LinkedHashMap<>();
    try (var context = TradingApplication.application().run(args)) {
      assertTrue(context.isActive());
      var plan = context.getBean(StrategyPlan.class);
      var analysisFactories =
          context.getBeanProvider(AnalysisProviderFactory.class).orderedStream().toList();
      var enabledIds = context.getBean(StrategyProperties.class).enabledProfileIds();
      var effectiveAnalysis =
          InstalledProviders.analysisProviders(
                  analysisFactories, context.getBean(TradingSessionCalendar.class), enabledIds)
              .stream()
              .sorted(Comparator.comparing(f -> f.descriptor().providerId()))
              .toList();
      assertTrue(
          effectiveAnalysis.stream()
              .anyMatch(
                  f -> f.descriptor().providerId().equals(JadeCapAnalysisProvider.PROVIDER_ID)));
      assertTrue(
          effectiveAnalysis.stream()
              .anyMatch(f -> f.descriptor().providerId().equals(TtfmDetectorProvider.PROVIDER_ID)));
      assertEquals(2, plan.strategies().size());
      document.put(
          "analysisProviders",
          effectiveAnalysis.stream().map(P6DescriptorInventoryTest::analysis).toList());
      document.put(
          "strategyProfiles",
          plan.strategies().stream()
              .map(enabled -> strategy(enabled.descriptor()))
              .sorted(Comparator.comparing(s -> (String) s.get("profileId")))
              .toList());
    }

    String json =
        JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(document);
    assertFalse(json.isBlank());
    assertTrue(json.contains("\"providerId\" : \"jadecap-detectors\""));
    assertTrue(json.contains("\"providerId\" : \"ttfm-detectors\""));
    assertTrue(json.contains("\"profileId\" : \"JADECAP_POC_H1_M5\""));
    assertTrue(json.contains("\"profileId\" : \"TTFM_2027_POC_FIXED_H4_M15\""));
    assertTrue(json.contains("\"apiVersion\""));
    assertTrue(json.contains("\"priority\""));

    String destination = System.getProperty("p6.descriptor.inventory");
    if (destination != null && !destination.isBlank()) {
      Path output = Path.of(destination).toAbsolutePath();
      Files.createDirectories(output.getParent());
      Files.writeString(output, json + "\n");
      assertTrue(Files.isRegularFile(output));
    }
  }

  private static Map<String, Object> analysis(AnalysisProviderFactory factory) {
    var descriptor = factory.descriptor();
    var capabilities = new ArrayList<String>();
    descriptor.providedCapabilities().stream()
        .map(item -> item.value())
        .sorted()
        .forEach(capabilities::add);
    var required = new ArrayList<String>();
    descriptor.requiredCapabilities().stream()
        .map(item -> item.value())
        .sorted()
        .forEach(required::add);
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("providerId", descriptor.providerId());
    document.put("providerVersion", descriptor.providerVersion());
    document.put("apiVersion", descriptor.apiVersion());
    document.put("providedCapabilities", capabilities);
    document.put("requiredCapabilities", required);
    return document;
  }

  private static Map<String, Object> strategy(StrategyProfileDescriptor descriptor) {
    var required = new ArrayList<String>();
    descriptor.requiredCapabilities().stream()
        .map(item -> item.value())
        .sorted()
        .forEach(required::add);
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("profileId", descriptor.profileId());
    document.put("providerVersion", descriptor.providerVersion());
    document.put("apiVersion", descriptor.apiVersion());
    document.put("priority", descriptor.priority());
    document.put("requiredCapabilities", required);
    return document;
  }
}
