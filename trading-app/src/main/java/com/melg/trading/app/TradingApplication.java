package com.melg.trading.app;

import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.marketdata.instruments.InstrumentMetadataSet;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({
  ReplayCoordinator.class,
  ReplayConfiguration.class,
  ReplaySnapshotConfiguration.class,
  StrategyConfiguration.class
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
      Binder.get(context.getEnvironment())
          .bindOrCreate(TradingProperties.PREFIX, TradingProperties.class);
      StrategyProperties strategyProperties =
          Binder.get(context.getEnvironment())
              .bind(StrategyProperties.PREFIX, StrategyProperties.class)
              .orElseGet(StrategyProperties::empty);
      context.getBeanFactory().registerSingleton("strategyProperties", strategyProperties);
      MarketDataProperties marketData =
          Binder.get(context.getEnvironment())
              .bind(MarketDataProperties.PREFIX, MarketDataProperties.class)
              .orElse(null);
      if (marketData != null) {
        composeMarketData(context, marketData);
      }
    });
    return application;
  }

  /**
   * Validates the configured inputs and, only when every input passes, registers the composed
   * market-data source and aggregation. A failure here aborts startup before refresh, so no source
   * is ever opened for an invalid configuration.
   */
  private static void composeMarketData(
      ConfigurableApplicationContext context, MarketDataProperties properties) {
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
    List<Timeframe> timeframes =
        properties.timeframes().stream().map(Timeframe::fromLabel).toList();
    context.getBeanFactory().registerSingleton("marketDataProperties", properties);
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
