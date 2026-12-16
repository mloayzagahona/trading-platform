package com.melg.trading.app;

import com.melg.trading.backtesting.PassthroughBarAggregation;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.marketdata.provenance.ProvenanceManifest;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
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
  ApplicationRunner replay(
      ObjectProvider<BarSource> sources,
      ObjectProvider<BarAggregation> aggregations,
      Supplier<MarketSnapshotListener> replaySnapshotListeners,
      ObjectProvider<MarketDataProperties> marketDataProperties,
      ObjectProvider<ProvenanceManifestWriter> manifestWriter,
      ReplayCoordinator coordinator) {
    return args -> {
      BarSource source = sources.getIfAvailable();
      if (source == null) {
        throw new IllegalStateException("No market-data source configured for BACKTEST");
      }
      BarAggregation aggregation = aggregations.getIfAvailable(PassthroughBarAggregation::new);
      coordinator.replay(source, aggregation, replaySnapshotListeners.get());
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
