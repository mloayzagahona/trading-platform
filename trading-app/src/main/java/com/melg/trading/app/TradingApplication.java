package com.melg.trading.app;

import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.marketdata.instruments.InstrumentMetadataSet;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({
  ReplayCoordinator.class,
  ReplayConfiguration.class,
  DatabaseProfileConfiguration.class,
  TimescaleReplayConfiguration.class,
  ReplaySnapshotConfiguration.class,
  StrategyConfiguration.class,
  BacktestingConfiguration.class,
  TpM1AcquisitionConfiguration.class
})
public class TradingApplication {
  public static void main(String[] args) {
    application().run(args).close();
  }

  static SpringApplication application() {
    SpringApplication application = new SpringApplication(TradingApplication.class);
    application.setWebApplicationType(WebApplicationType.NONE);
    application.setBannerMode(Banner.Mode.OFF);
    application.setLogStartupInfo(false);
    // Bind before context refresh so invalid settings cannot initialize a market-data source.
    application.addInitializers(context -> {
      Binder binder = Binder.get(context.getEnvironment());
      rejectUnknownKeys(binder, TradingProperties.PREFIX, TradingProperties.KNOWN_KEYS);
      rejectUnknownKeys(
          binder,
          TpM1AcquisitionConfiguration.TP_M1_PREFIX,
          TpM1AcquisitionConfiguration.TP_M1_KNOWN_KEYS);
      TradingProperties trading =
          binder.bindOrCreate(TradingProperties.PREFIX, TradingProperties.class);
      if (TradingProperties.TIMESCALEDB.equals(trading.profile())) {
        DatabaseProfileConfiguration.install(context, binder);
        return;
      }
      BacktestingProperties backtesting = bindBacktesting(binder);
      if (backtesting != null) {
        context.getBeanFactory().registerSingleton("backtestingProperties", backtesting);
      }
      StrategyProperties strategyProperties = bindStrategyProperties(binder);
      context.getBeanFactory().registerSingleton("strategyProperties", strategyProperties);
      rejectUnknownKeys(binder, MarketDataProperties.PREFIX, MarketDataProperties.KNOWN_KEYS);
      MarketDataProperties marketData =
          binder.bind(MarketDataProperties.PREFIX, MarketDataProperties.class).orElse(null);
      if (backtesting != null && marketData == null) {
        throw MarketDataInputException.forProperty(
            "trading.market-data", "market-data configuration is required for P4 backtesting");
      }
      if (marketData != null) {
        composeMarketData(context, marketData, backtesting);
      }
      rejectUnknownKeys(binder, JadeCapInstallation.PREFIX, JadeCapInstallation.KNOWN_KEYS);
      if (JadeCapInstallation.enabled(strategyProperties)) {
        JadeCapInstallation.install(context, binder, marketData, backtesting);
      }
    });
    return application;
  }

  /**
   * Validates the configured inputs and, only when every input passes, registers the composed
   * market-data source and aggregation. A failure here aborts startup before refresh, so no source
   * is ever opened for an invalid configuration.
   */
  static BacktestingProperties bindBacktesting(Binder binder) {
    BindResult<Map<String, Object>> raw =
        binder.bind(BacktestingProperties.PREFIX, Bindable.mapOf(String.class, Object.class));
    if (!raw.isBound() || raw.get().isEmpty()) {
      return null;
    }
    BacktestingProperties.rejectUnknownKeys(raw.get());
    try {
      return binder
          .bind(BacktestingProperties.PREFIX, BacktestingProperties.class)
          .orElseThrow(() ->
              MarketDataInputException.forProperty(
                  BacktestingProperties.PREFIX, "backtesting configuration is incomplete"));
    } catch (MarketDataInputException e) {
      throw e;
    } catch (RuntimeException e) {
      throw MarketDataInputException.forProperty(BacktestingProperties.PREFIX, e.getMessage());
    }
  }

  static StrategyProperties bindStrategyProperties(Binder binder) {
    rejectUnknownKeys(binder, StrategyProperties.PREFIX, StrategyProperties.KNOWN_KEYS);
    return binder
        .bind(StrategyProperties.PREFIX, StrategyProperties.class)
        .orElseGet(StrategyProperties::empty);
  }

  /**
   * Rejects raw keys outside the namespace's documented contract before optional binding silently
   * swallows them. Absent namespaces are skipped, so the P0 in-memory fixture path and partial
   * configurations stay unaffected. Like the surrounding initializer, this runs before refresh, so
   * a rejected configuration never opens a market-data source.
   */
  static void rejectUnknownKeys(Binder binder, String prefix, List<String> knownKeys) {
    BindResult<Map<String, Object>> raw =
        binder.bind(prefix, Bindable.mapOf(String.class, Object.class));
    if (!raw.isBound()) {
      return;
    }
    String namespace = prefix.substring(prefix.lastIndexOf('.') + 1);
    for (String key : raw.get().keySet()) {
      if (!knownKeys.contains(kebabCase(key))) {
        throw MarketDataInputException.forProperty(
            prefix + "." + key, "unknown " + namespace + " property");
      }
    }
  }

  private static String kebabCase(String value) {
    return value.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
  }

  private static void composeMarketData(
      ConfigurableApplicationContext context,
      MarketDataProperties properties,
      BacktestingProperties backtesting) {
    Path csv = Path.of(properties.csvPath());
    Path metadataFile = Path.of(properties.instrumentMetadataPath());
    Path calendarFile = Path.of(properties.calendarPath());
    if (!Files.isReadable(csv)) {
      throw new MarketDataInputException(csv.toString(), null, "file is missing or unreadable");
    }
    InstrumentMetadataSet metadataSet = InstrumentMetadataLoader.load(metadataFile);
    InstrumentMetadata instrument;
    try {
      instrument = metadataSet.requireContract(properties.contractId());
    } catch (IllegalArgumentException e) {
      throw new MarketDataInputException(metadataFile.toString(), null, e.getMessage());
    }
    YamlExchangeCalendar calendar = CalendarLoader.load(calendarFile);
    if (!calendar.version().equals(properties.calendarRevision())) {
      throw new MarketDataInputException(
          calendarFile.toString(),
          null,
          "calendar revision mismatch: configured="
              + properties.calendarRevision()
              + ", loaded="
              + calendar.version());
    }
    Path resultsDirectory = Path.of(properties.resultsDirectory());
    if (!Files.isDirectory(resultsDirectory) || !Files.isWritable(resultsDirectory)) {
      throw new MarketDataInputException(
          resultsDirectory.toString(),
          null,
          "results directory is missing, not a directory, or not writable");
    }
    BigDecimal pointValue =
        instrument.multiplier() != null ? instrument.multiplier() : instrument.pointValue();
    if (backtesting != null
        && instrument.multiplier() != null
        && instrument.pointValue() != null
        && instrument.multiplier().compareTo(instrument.pointValue()) != 0) {
      throw new MarketDataInputException(
          metadataFile.toString(),
          null,
          "conflicting pointValue and multiplier for contract " + properties.contractId());
    }
    List<Timeframe> timeframes =
        properties.timeframes().stream().map(Timeframe::fromLabel).toList();
    context.getBeanFactory().registerSingleton("marketDataProperties", properties);
    context
        .getBeanFactory()
        .registerSingleton(
            "instrumentFacts",
            new InstrumentFacts(
                properties.contractId(),
                instrument.root(),
                instrument.exchange(),
                instrument.tickSize(),
                pointValue,
                instrument.currency()));
    context
        .getBeanFactory()
        .registerSingleton(
            "inputIdentities",
            new InputIdentities(
                InputDigest.sha256(csv),
                InputDigest.sha256(metadataFile),
                InputDigest.sha256(calendarFile),
                calendar.version()));
    context
        .getBeanFactory()
        .registerSingleton("tradingSessionCalendar", new YamlTradingSessionCalendar(calendar));
    context.getBeanFactory().registerSingleton("exchangeCalendar", calendar);
    context
        .getBeanFactory()
        .registerSingleton("provenanceManifestWriter", new ProvenanceManifestWriter());
    context
        .getBeanFactory()
        .registerSingleton(
            "csvBarSource", new CsvBarSource(csv, properties.contractId(), instrument.tickSize()));
    context
        .getBeanFactory()
        .registerSingleton(
            "sessionBarAggregation",
            new SessionBarAggregator(
                calendar,
                timeframes,
                new ReplayRange(properties.startInstant(), properties.endInstant()),
                csv));
  }
}
