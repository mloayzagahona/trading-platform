package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import com.melg.trading.strategies.jadecap.JadeCapStrategyProvider;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Writes actual installed provider/profile descriptors for companion P6 provenance. */
class P6DescriptorInventoryTest {
  @Test
  void writesInstalledDescriptorInventoryWhenRequested() throws Exception {
    Path fixture = Path.of("../data/synthetic/p4-replay").toAbsolutePath().normalize();
    YamlExchangeCalendar calendar = CalendarLoader.load(fixture.resolve("calendar.yaml"));
    TradingSessionCalendar sessions = new YamlTradingSessionCalendar(calendar);
    AnalysisProviderFactory jadeCapAnalysis = new JadeCapAnalysisProvider(12, calendar);
    AnalysisProviderFactory ttfmAnalysis = new TtfmDetectorProvider(sessions);
    StrategyProviderFactory ttfmStrategy =
        new TtfmStrategyProvider(
            TtfmProfileConfig.forInstrument(
                TtfmProfileConfig.PROFILE_ID, "MNQ-SYNTHETIC", new BigDecimal("0.25"), 1),
            sessions);
    StrategyProviderFactory jadeCapStrategy =
        new JadeCapStrategyProvider(
            new JadeCapProfileConfig("MNQ-SYNTHETIC", new BigDecimal("0.25"), 1, 12),
            sessions,
            calendar,
            JadeCapAnalysisProvider.OUTSIDE,
            JadeCapAnalysisProvider.LOCATION_EQ);

    Map<String, Object> document = new LinkedHashMap<>();
    document.put("analysisProviders", List.of(analysis(jadeCapAnalysis), analysis(ttfmAnalysis)));
    document.put("strategyProfiles", List.of(strategy(jadeCapStrategy), strategy(ttfmStrategy)));
    String json =
        JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(document);
    assertFalse(json.isBlank());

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

  private static Map<String, Object> strategy(StrategyProviderFactory factory) {
    var descriptor = factory.descriptor();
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
