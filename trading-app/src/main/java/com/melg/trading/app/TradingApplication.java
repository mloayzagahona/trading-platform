package com.melg.trading.app;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.backtesting.PassthroughBarAggregation;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.marketdata.instruments.InstrumentMetadataSet;
import com.melg.trading.marketdata.provenance.ProvenanceManifest;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(ReplayCoordinator.class)
public class TradingApplication {
  private static final DateTimeFormatter REPLAY_TIMESTAMP =
      DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.of("America/New_York"));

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

  /** Renders replay timestamps for operators in New York civil time with the effective offset. */
  @Bean
  MarketSnapshotListener consoleSnapshotListener() {
    return snapshot ->
        System.out.printf(
            "Snapshot watermark=%s entries=%d%n",
            REPLAY_TIMESTAMP.format(snapshot.watermark()), snapshot.entries().size());
  }

  @Bean
  MarketSnapshotListener analysisSnapshotListener(
      ObjectProvider<AnalysisProviderFactory> analysisProviders,
      List<AnalysisResultListener> resultListeners) {
    var factories = analysisProviders.orderedStream().toList();
    if (factories.isEmpty()) {
      return snapshot -> {};
    }
    var plan = new AnalysisProviderRegistry(factories).resolve();
    AnalysisResultListener resultListener =
        (snapshot, results) -> {
          for (AnalysisResultListener listener : resultListeners) {
            listener.onResults(snapshot, results);
          }
        };
    var consumer = new AnalysisConsumer(plan, resultListener);
    return consumer::onSnapshot;
  }

  @Bean
  ApplicationRunner replay(
      ObjectProvider<BarSource> sources,
      ObjectProvider<BarAggregation> aggregations,
      ObjectProvider<MarketSnapshotListener> listeners,
      ObjectProvider<MarketDataProperties> marketDataProperties,
      ObjectProvider<ProvenanceManifestWriter> manifestWriter,
      ReplayCoordinator coordinator) {
    return args -> {
      BarSource source = sources.getIfAvailable();
      if (source == null) {
        throw new IllegalStateException("No market-data source configured for BACKTEST");
      }
      BarAggregation aggregation = aggregations.getIfAvailable(PassthroughBarAggregation::new);
      var listenerChain = listeners.orderedStream().toList();
      MarketSnapshotListener composite =
          snapshot -> listenerChain.forEach(each -> each.onSnapshot(snapshot));
      coordinator.replay(source, aggregation, composite);
      publishManifest(marketDataProperties.getIfAvailable(), manifestWriter.getIfAvailable());
      System.out.println("ReplayCompleted orders=0");
    };
  }

  /**
   * Publishes the success-only provenance manifest after replay completes. A manifest write failure
   * fails the run rather than degrading provenance.
   */
  private static void publishManifest(
      MarketDataProperties properties, ProvenanceManifestWriter writer) {
    if (properties == null || writer == null) {
      return;
    }
    try {
      writer.write(
          ProvenanceManifest.of(
              Path.of(properties.csvPath()),
              Path.of(properties.instrumentMetadataPath()),
              Path.of(properties.calendarPath()),
              properties.effectiveConfiguration(),
              properties.calendarRevision()),
          Path.of(properties.resultsDirectory()));
    } catch (IOException e) {
      throw new IllegalStateException("failed to write provenance manifest: " + e.getMessage(), e);
    }
  }
}
