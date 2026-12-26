package com.melg.trading.app;

import com.melg.trading.app.marketdata.SnapshotBarSource;
import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import java.util.Objects;
import java.util.function.Supplier;

/** Runs the existing P4 replay engine against one pinned TimescaleDB snapshot. */
final class TimescaleReplayRunner {
  private static final String SHA256 = "[0-9a-f]{64}";

  private final BacktestingEngine engine;
  private final Supplier<BacktestEvaluationPort> evaluationPorts;
  private final Supplier<StrategyPlan> plan;
  private final Supplier<JadeCapProfileConfig> jadeCap;
  private final InstrumentFacts facts;
  private final BacktestingProperties backtesting;
  private final YamlExchangeCalendar calendar;
  private final TimescaleReplayProperties properties;

  TimescaleReplayRunner(
      BacktestingEngine engine,
      Supplier<BacktestEvaluationPort> evaluationPorts,
      Supplier<StrategyPlan> plan,
      Supplier<JadeCapProfileConfig> jadeCap,
      InstrumentFacts facts,
      BacktestingProperties backtesting,
      YamlExchangeCalendar calendar,
      TimescaleReplayProperties properties) {
    this.engine = Objects.requireNonNull(engine, "engine");
    this.evaluationPorts = Objects.requireNonNull(evaluationPorts, "evaluationPorts");
    this.plan = Objects.requireNonNull(plan, "plan");
    this.jadeCap = Objects.requireNonNull(jadeCap, "jadeCap");
    this.facts = Objects.requireNonNull(facts, "facts");
    this.backtesting = Objects.requireNonNull(backtesting, "backtesting");
    this.calendar = Objects.requireNonNull(calendar, "calendar");
    this.properties = Objects.requireNonNull(properties, "properties");
  }

  BacktestResult execute(SnapshotRepository repository) {
    try (SnapshotHandle handle = repository.open(new DatasetId(properties.datasetId()))) {
      SnapshotMetadata metadata = handle.metadata();
      requireValidMetadata(metadata);
      StrategyPlan resolvedPlan = plan.get();
      JadeCapProfileConfig resolvedJadeCap = jadeCap.get();
      BacktestConfiguration config = backtesting.toConfiguration();
      InputIdentities identities =
          new InputIdentities(
              metadata.m1LogicalDigest(),
              InputDigest.sha256(properties.instrumentMetadataFile()),
              InputDigest.sha256(properties.calendarFile()),
              calendar.version());
      String semantic =
          ReplayConfiguration.semanticConfiguration(
              semanticConfiguration(properties, metadata), resolvedPlan, config, resolvedJadeCap);
      BarSource source =
          new SnapshotBarSource(
              repository,
              handle.id(),
              properties.contractId(),
              properties.startInstant(),
              properties.endInstant());
      BarAggregation aggregation =
          new SessionBarAggregator(
              calendar,
              properties.timeframeValues(),
              new ReplayRange(properties.startInstant(), properties.endInstant()),
              properties.calendarFile());
      BacktestRequest request =
          new BacktestRequest(
              config,
              facts,
              identities,
              semantic,
              ReplayConfiguration.runProvenance(resolvedPlan),
              properties.resultsPath());
      BacktestResult result = engine.execute(request, source, aggregation, evaluationPorts.get());
      EffectiveConfig.resolve(resolvedPlan, facts, config)
          .ifPresent(effective ->
              ReplayConfiguration.publishEffectiveConfig(effective, result.runDirectory()));
      return result;
    }
  }

  static String semanticConfiguration(
      TimescaleReplayProperties properties, SnapshotMetadata metadata) {
    return properties.semanticConfiguration()
        + "\nsnapshot.contentDigest="
        + metadata.contentDigest()
        + "\nsnapshot.m1LogicalDigest="
        + metadata.m1LogicalDigest();
  }

  private void requireValidMetadata(SnapshotMetadata metadata) {
    if (!metadata.profileId().equals(properties.profileId())) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "snapshot profile mismatch");
    }
    if (!isSha256(metadata.m1LogicalDigest())) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "M1 logical digest is invalid");
    }
    if (!isSha256(metadata.contentDigest())) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "snapshot content digest is invalid");
    }
  }

  private static boolean isSha256(String value) {
    return value != null && value.matches(SHA256);
  }
}
