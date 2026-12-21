package com.melg.trading.app;

import static com.melg.trading.app.AnalysisReplayFixture.OUTPUT;
import static com.melg.trading.app.AnalysisReplayFixture.firstBar;
import static com.melg.trading.app.AnalysisReplayFixture.readyProvider;
import static com.melg.trading.app.AnalysisReplayFixture.replayArgs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class P3StartupAndManifestTest {
  @TempDir Path results;

  @Test
  void invalidStrategyPlansRejectBeforeOpeningTheSource() {
    var missing = new CapabilityId("missing-capability");
    var other = new CapabilityId("other-capability");
    var enabledFactory = strategy("needs", StrategyApi.CURRENT, Set.of(missing));
    assertRejected(
        "duplicate strategy profile ID",
        List.of(
            strategy("dup", StrategyApi.CURRENT, Set.of()),
            strategy("dup", StrategyApi.CURRENT, Set.of())),
        List.of(),
        new String[] {});
    assertRejected(
        "incompatible strategy API version",
        List.of(strategy("old", "old-version", Set.of())),
        List.of(),
        new String[] {});
    assertRejected(
        "unknown enabled strategy profile",
        List.of(),
        List.of(),
        new String[] {"--trading.strategies.enabled-profile-ids=unknown"});
    assertRejected(
        "missing required analysis capability",
        List.of(enabledFactory),
        List.of(),
        new String[] {"--trading.strategies.enabled-profile-ids=needs"});
    assertRejected(
        "ambiguous analysis capability",
        List.of(enabledFactory),
        List.of(readyProvider("p1", missing, Set.of()), readyProvider("p2", missing, Set.of())),
        new String[] {"--trading.strategies.enabled-profile-ids=needs"});
  }

  @Test
  void restrictedProfileRejectsMissingDetectorAndDuplicateIdsBeforeOpeningSource() {
    var profile = TtfmProfileConfig.PROFILE_ID;
    var ttfm =
        (StrategyProviderFactory)
            new TtfmStrategyProvider(
                TtfmProfileConfig.defaults(profile), P3ReplayHarness.calendar());
    assertRejected(
        "missing required analysis capability: ttfm.alignment.v1 for profile " + profile,
        List.of(ttfm),
        List.of(),
        new String[] {"--trading.strategies.enabled-profile-ids=" + profile});
    assertRejected(
        "duplicate strategy profile ID: " + profile,
        List.of(ttfm, ttfm),
        List.of(),
        new String[] {"--trading.strategies.enabled-profile-ids=" + profile});
  }

  @Test
  void manifestRecordsStrategyMetadataOnlyWhenComposed() throws Exception {
    // No-strategy run keeps the original five-field manifest shape and configuration SHA.
    var noComp = TradingApplication.application();
    try (var context = noComp.run(replayArgs(results))) {
      assertTrue(context.isActive());
    }
    JsonNode noCompJson =
        JsonMapper.builder().build().readTree(Files.readString(results.resolve("manifest.json")));
    assertEquals(
        List.of(
            "csvSha256",
            "instrumentMetadataSha256",
            "calendarSha256",
            "configurationSha256",
            "calendarVersion"),
        noCompJson.propertyNames().stream().toList());
    var root = Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
    String effective =
        String.join(
            "\n",
            "calendarRevision=2026-01",
            "contractId=MNQ-SYNTHETIC",
            "csvPath=" + root.resolve("bars.csv"),
            "end=2026-01-15T14:35:00Z",
            "instrumentMetadataPath=" + root.resolve("instruments.yaml"),
            "resultsDirectory=" + results,
            "start=2026-01-15T14:30:00Z",
            "timeframes=1m");
    String expectedConfigHash =
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(effective.getBytes(StandardCharsets.UTF_8)));
    assertEquals(expectedConfigHash, noCompJson.get("configurationSha256").asString());

    Path composedResults = results.resolveSibling(results.getFileName() + "-composed");
    Files.createDirectories(composedResults);
    var composed = TradingApplication.application();
    composed.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "testProvider", (AnalysisProviderFactory) readyProvider("up", OUTPUT, Set.of()));
      beans.registerSingleton(
          "testStrategy",
          (StrategyProviderFactory) strategy("test-profile", StrategyApi.CURRENT, Set.of(OUTPUT)));
    });
    String[] args = replayArgs(composedResults);
    String[] withStrategy = new String[args.length + 1];
    System.arraycopy(args, 0, withStrategy, 0, args.length);
    withStrategy[args.length] = "--trading.strategies.enabled-profile-ids=test-profile";
    try (var context = composed.run(withStrategy)) {
      assertTrue(context.isActive());
    }
    JsonNode json =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(composedResults.resolve("manifest.json")));
    assertEquals(List.of("test-profile"), list(json.get("enabledProfileIds")));
    assertEquals(List.of("2"), list(json.get("strategyApiVersions")));
    assertEquals(List.of("1"), list(json.get("providerApiVersions")));
    assertEquals("up", json.get("capabilityBindings").get("output").asString());
    assertNotEquals(
        noCompJson.get("configurationSha256").asString(),
        json.get("configurationSha256").asString());
    assertTrue(json.propertyNames().stream().anyMatch("enabledProfileIds"::equals));
  }

  private static List<String> list(JsonNode array) {
    var values = new java.util.ArrayList<String>();
    array.forEach(node -> values.add(node.asString()));
    return values;
  }

  private static void assertRejected(
      String diagnostic,
      List<StrategyProviderFactory> strategies,
      List<AnalysisProviderFactory> analysisProviders,
      String[] extraArgs) {
    var opened = new AtomicInteger();
    BarSource source =
        () -> {
          opened.incrementAndGet();
          return Stream.of(firstBar());
        };
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSource", source);
      int index = 0;
      for (var strategy : strategies) {
        beans.registerSingleton("testStrategy" + index++, strategy);
      }
      index = 0;
      for (var provider : analysisProviders) {
        beans.registerSingleton("testProvider" + index++, provider);
      }
    });
    var args = new String[extraArgs.length];
    System.arraycopy(extraArgs, 0, args, 0, extraArgs.length);
    var failure = assertThrows(Exception.class, () -> application.run(args));
    var cause = NestedExceptionUtils.getMostSpecificCause(failure);
    assertTrue(cause.getMessage().contains(diagnostic), cause::getMessage);
    assertEquals(0, opened.get(), diagnostic);
  }

  private static StrategyProviderFactory strategy(
      String id, String api, Set<CapabilityId> required) {
    var descriptor = new StrategyProfileDescriptor(id, "1", api, 10, required);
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
}
