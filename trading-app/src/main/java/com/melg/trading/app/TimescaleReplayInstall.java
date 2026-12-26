package com.melg.trading.app;

import com.melg.trading.app.marketdata.SnapshotComposition;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.OriginRevocationGate;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.marketdata.instruments.InstrumentMetadataSet;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;

/** Installs the production TimescaleDB replay singletons before context refresh. */
final class TimescaleReplayInstall {
  private TimescaleReplayInstall() {}

  static void install(ConfigurableApplicationContext context, Binder binder) {
    TimescaleReplayProperties replay =
        binder
            .bind(TimescaleReplayProperties.PREFIX, TimescaleReplayProperties.class)
            .orElseThrow(() ->
                MarketDataInputException.forProperty(
                    "trading.replay", "replay configuration is incomplete"));
    BacktestingProperties backtesting = TradingApplication.bindBacktesting(binder);
    if (backtesting == null) {
      throw MarketDataInputException.forProperty(
          "trading.replay", "timescaledb replay requires trading.backtesting settings");
    }
    StrategyProperties strategies = TradingApplication.bindStrategyProperties(binder);
    Path metadataFile = replay.instrumentMetadataFile();
    InstrumentMetadataSet metadataSet = InstrumentMetadataLoader.load(metadataFile);
    InstrumentMetadata instrument;
    try {
      instrument = metadataSet.requireContract(replay.contractId());
    } catch (IllegalArgumentException exception) {
      throw new MarketDataInputException(metadataFile.toString(), null, exception.getMessage());
    }
    Path calendarFile = replay.calendarFile();
    YamlExchangeCalendar calendar = CalendarLoader.load(calendarFile);
    if (!calendar.version().equals(replay.calendarRevision())) {
      throw MarketDataInputException.forProperty(
          "trading.replay.calendar-revision",
          "calendar revision mismatch: configured="
              + replay.calendarRevision()
              + ", loaded="
              + calendar.version());
    }
    Path resultsDirectory = replay.resultsPath();
    if (!Files.isDirectory(resultsDirectory) || !Files.isWritable(resultsDirectory)) {
      throw MarketDataInputException.forProperty(
          "trading.replay.results-directory",
          "results directory is missing, not a directory, or not writable");
    }
    BigDecimal pointValue =
        instrument.multiplier() != null ? instrument.multiplier() : instrument.pointValue();
    if (instrument.multiplier() != null
        && instrument.pointValue() != null
        && instrument.multiplier().compareTo(instrument.pointValue()) != 0) {
      throw new MarketDataInputException(
          metadataFile.toString(),
          null,
          "conflicting pointValue and multiplier for contract " + replay.contractId());
    }
    var beans = context.getBeanFactory();
    beans.registerSingleton("timescaleReplayProperties", replay);
    beans.registerSingleton("backtestingProperties", backtesting);
    beans.registerSingleton("strategyProperties", strategies);
    beans.registerSingleton(
        "instrumentFacts",
        new InstrumentFacts(
            replay.contractId(),
            instrument.root(),
            instrument.exchange(),
            instrument.tickSize(),
            pointValue,
            instrument.currency()));
    beans.registerSingleton("tradingSessionCalendar", new YamlTradingSessionCalendar(calendar));
    beans.registerSingleton("exchangeCalendar", calendar);
    beans.registerSingleton("snapshotComposition", composition(replay));
  }

  static SnapshotComposition composition(TimescaleReplayProperties properties) {
    String datasetId = properties.datasetId();
    String profileId = properties.profileId();
    String source = properties.source();
    String account = properties.account();
    Instant start = properties.startInstant();
    Instant end = properties.endInstant();
    return new SnapshotComposition(
        id ->
            id.value().equals(datasetId)
                ? new AccessScope(Operation.REPLAY, profileId, source, account, id.value(), null)
                : null,
        profile ->
            profile.equals(profileId)
                ? new AccessScope(
                    Operation.REPLAY,
                    profileId,
                    source,
                    account,
                    null,
                    new PlannedRange(start, end))
                : null,
        new OriginRevocationGate(
            scope ->
                source.equals(scope.source()) && account.equals(scope.account())
                    ? Origin.LICENSED
                    : Origin.UNKNOWN,
            RevocationGate.NONE),
        id -> null,
        Path.of(""),
        Clock.systemUTC());
  }
}
