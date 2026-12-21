package com.melg.trading.app;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.PassthroughBarAggregation;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RunProvenance;
import com.melg.trading.marketdata.provenance.ProvenanceManifest;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires CLI replay and its console snapshot Observer. */
@Configuration(proxyBeanMethods = false)
class ReplayConfiguration {
  private static final DateTimeFormatter REPLAY_TIMESTAMP =
      DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.of("America/New_York"));

  /** Renders replay timestamps for operators in New York civil time with the effective offset. */
  @Bean
  MarketSnapshotListener consoleSnapshotListener() {
    return snapshot ->
        System.out.printf(
            "Snapshot watermark=%s entries=%d%n",
            REPLAY_TIMESTAMP.format(snapshot.watermark()), snapshot.entries().size());
  }

  @Bean
  @ConditionalOnProperty(
      name = "trading.profile",
      havingValue = TradingProperties.OFFLINE,
      matchIfMissing = true)
  ApplicationRunner replay(
      ObjectProvider<BarSource> sources,
      ObjectProvider<BarAggregation> aggregations,
      Supplier<MarketSnapshotListener> replaySnapshotListeners,
      Supplier<BacktestEvaluationPort> backtestEvaluationPorts,
      ObjectProvider<MarketDataProperties> marketDataProperties,
      ObjectProvider<BacktestingProperties> backtestingProperties,
      ObjectProvider<InstrumentFacts> instrumentFacts,
      ObjectProvider<InputIdentities> inputIdentities,
      ObjectProvider<ProvenanceManifestWriter> manifestWriter,
      ObjectProvider<StrategyPlan> strategyPlan,
      ObjectProvider<JadeCapProfileConfig> jadeCap,
      BacktestingEngine backtestingEngine,
      ReplayCoordinator coordinator) {
    return args -> {
      BarSource source = sources.getIfAvailable();
      if (source == null) {
        throw new IllegalStateException("No market-data source configured for BACKTEST");
      }
      BarAggregation aggregation = aggregations.getIfAvailable(PassthroughBarAggregation::new);
      StrategyPlan plan = strategyPlan.getIfAvailable(StrategyPlan::empty);
      BacktestingProperties backtesting = backtestingProperties.getIfAvailable();
      if (backtesting != null) {
        MarketDataProperties properties = marketDataProperties.getObject();
        BacktestConfiguration config = backtesting.toConfiguration();
        InstrumentFacts facts = instrumentFacts.getObject();
        EffectiveConfig effectiveConfig = EffectiveConfig.resolve(plan, facts, config).orElse(null);
        BacktestRequest request =
            new BacktestRequest(
                config,
                facts,
                inputIdentities.getObject(),
                semanticConfiguration(properties, plan, config, jadeCap.getIfAvailable()),
                runProvenance(plan),
                Path.of(properties.resultsDirectory()));
        BacktestResult result =
            backtestingEngine.execute(request, source, aggregation, backtestEvaluationPorts.get());
        publishEffectiveConfig(effectiveConfig, result.runDirectory());
        System.out.println("ReplayCompleted orders=" + result.orderCount());
        System.out.println("RunDirectory=" + result.runDirectory());
        return;
      }
      MarketDataProperties properties = marketDataProperties.getIfAvailable();
      coordinator.replay(source, aggregation, replaySnapshotListeners.get());
      if (properties != null) {
        EffectiveConfig effectiveConfig =
            EffectiveConfig.resolve(plan, instrumentFacts.getIfAvailable(), null).orElse(null);
        publishEffectiveConfig(effectiveConfig, Path.of(properties.resultsDirectory()));
      }
      publishManifest(properties, manifestWriter.getIfAvailable(), plan);
      System.out.println("ReplayCompleted orders=0");
    };
  }

  private static void publishEffectiveConfig(EffectiveConfig effectiveConfig, Path directory) {
    if (effectiveConfig == null) {
      return;
    }
    try {
      effectiveConfig.write(directory);
    } catch (IOException e) {
      throw new IllegalStateException("failed to write effective config: " + e.getMessage(), e);
    }
  }

  private static String semanticConfiguration(
      MarketDataProperties properties,
      StrategyPlan plan,
      BacktestConfiguration config,
      JadeCapProfileConfig jadeCap) {
    List<String> profileIds =
        plan.strategies().stream()
            .map(enabled -> enabled.descriptor().profileId())
            .sorted()
            .toList();
    String bindings =
        plan.capabilityBindings().entrySet().stream()
            .sorted(java.util.Map.Entry.comparingByKey())
            .map(entry -> entry.getKey() + "=" + entry.getValue())
            .collect(java.util.stream.Collectors.joining(","));
    StringBuilder builder = new StringBuilder(properties.semanticConfiguration());
    builder
        .append('\n')
        .append("strategies.profileIds=")
        .append(String.join(",", profileIds))
        .append('\n')
        .append("strategies.apiVersions=")
        .append(String.join(",", plan.strategyApiVersions()))
        .append('\n')
        .append("analysis.providerApiVersions=")
        .append(String.join(",", plan.providerApiVersions()))
        .append('\n')
        .append("analysis.bindings=")
        .append(bindings);
    if (jadeCap != null) {
      builder
          .append('\n')
          .append(JadeCapInstallation.LOOKBACK_PROPERTY)
          .append('=')
          .append(jadeCap.lookback());
    }
    for (String line : config.canonicalText().split("\n")) {
      builder.append('\n').append("backtesting.").append(line);
    }
    return builder.toString();
  }

  private static RunProvenance runProvenance(StrategyPlan plan) {
    List<String> profileIds =
        plan.strategies().stream()
            .map(enabled -> enabled.descriptor().profileId())
            .sorted()
            .toList();
    return new RunProvenance(
        profileIds,
        plan.strategyApiVersions(),
        plan.providerApiVersions(),
        plan.capabilityBindings(),
        softwareVersion());
  }

  private static String softwareVersion() {
    String version = TradingApplication.class.getPackage().getImplementationVersion();
    return version == null || version.isBlank() ? "0.1.0-SNAPSHOT" : version;
  }

  /**
   * Publishes the success-only provenance manifest after replay completes. A manifest write failure
   * fails the run rather than degrading provenance.
   */
  private static void publishManifest(
      MarketDataProperties properties, ProvenanceManifestWriter writer, StrategyPlan plan) {
    if (properties == null || writer == null) {
      return;
    }
    try {
      String effectiveConfiguration = properties.effectiveConfiguration();
      ProvenanceManifest manifest;
      if (plan.composed()) {
        List<String> profileIds =
            plan.strategies().stream()
                .map(enabled -> enabled.descriptor().profileId())
                .sorted()
                .toList();
        String extension =
            String.join(
                "\n",
                "strategies.profileIds=" + String.join(",", profileIds),
                "strategies.apiVersions=" + String.join(",", plan.strategyApiVersions()),
                "analysis.providerApiVersions=" + String.join(",", plan.providerApiVersions()),
                "analysis.bindings="
                    + plan.capabilityBindings().entrySet().stream()
                        .sorted(java.util.Map.Entry.comparingByKey())
                        .map(entry -> entry.getKey() + "=" + entry.getValue())
                        .collect(java.util.stream.Collectors.joining(",")));
        effectiveConfiguration = effectiveConfiguration + "\n" + extension;
        manifest =
            ProvenanceManifest.of(
                Path.of(properties.csvPath()),
                Path.of(properties.instrumentMetadataPath()),
                Path.of(properties.calendarPath()),
                effectiveConfiguration,
                properties.calendarRevision(),
                profileIds,
                plan.strategyApiVersions(),
                plan.providerApiVersions(),
                plan.capabilityBindings());
      } else {
        manifest =
            ProvenanceManifest.of(
                Path.of(properties.csvPath()),
                Path.of(properties.instrumentMetadataPath()),
                Path.of(properties.calendarPath()),
                effectiveConfiguration,
                properties.calendarRevision());
      }
      writer.write(manifest, Path.of(properties.resultsDirectory()));
    } catch (IOException e) {
      throw new IllegalStateException("failed to write provenance manifest: " + e.getMessage(), e);
    }
  }
}
