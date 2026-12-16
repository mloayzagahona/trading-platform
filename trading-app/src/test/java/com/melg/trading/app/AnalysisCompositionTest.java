package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class AnalysisCompositionTest {
  private static final CapabilityId OUTPUT = new CapabilityId("output");
  private static final AtomicInteger OPENED = new AtomicInteger();
  private static final AtomicInteger EVALUATED = new AtomicInteger();
  private static final List<Instant> WATERMARKS = new ArrayList<>();
  private static final List<List<AnalysisResult>> RESULTS = new ArrayList<>();

  @Test
  void discoversConfigurationBeansAndExecutesProvider() {
    OPENED.set(0);
    EVALUATED.set(0);
    var application = TradingApplication.application();
    application.addPrimarySources(Set.of(SourceConfig.class, ValidConfig.class));
    try (var context = application.run()) {
      assertTrue(context.isActive());
    }
    assertEquals(1, OPENED.get());
    assertEquals(1, EVALUATED.get());
  }

  @Test
  void rejectsInvalidPlansBeforeOpeningSource() {
    for (var config :
        List.of(
            DuplicateConfig.class,
            IncompatibleConfig.class,
            MissingConfig.class,
            AmbiguousConfig.class,
            CycleConfig.class)) {
      OPENED.set(0);
      var application = TradingApplication.application();
      application.addPrimarySources(Set.of(SourceConfig.class, config));
      assertThrows(Exception.class, application::run);
      assertEquals(0, OPENED.get(), config.getSimpleName());
    }
  }

  @Test
  void providerFailurePreventsSuccessManifest(@TempDir Path results) throws Exception {
    var root = Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
    var application = TradingApplication.application();
    application.addPrimarySources(Set.of(FailingConfig.class));
    var failure =
        assertThrows(
            Exception.class,
            () ->
                application.run(
                    "--trading.market-data.start=2026-01-15T14:30:00Z",
                    "--trading.market-data.end=2026-01-15T14:35:00Z",
                    "--trading.market-data.csv-path=" + root.resolve("bars.csv"),
                    "--trading.market-data.instrument-metadata-path="
                        + root.resolve("instruments.yaml"),
                    "--trading.market-data.calendar-path=" + root.resolve("calendar.yaml"),
                    "--trading.market-data.contract-id=MNQ-SYNTHETIC",
                    "--trading.market-data.timeframes=1m",
                    "--trading.market-data.calendar-revision=2026-01",
                    "--trading.market-data.results-directory=" + results));
    Throwable cause = failure;
    while (cause.getCause() != null && !cause.getMessage().contains("analysis provider=")) {
      cause = cause.getCause();
    }
    assertTrue(cause.getMessage().contains("provider=failing"));
    assertTrue(cause.getMessage().contains("output"));
    assertTrue(cause.getMessage().contains("2026-01-15T14:31:00Z"));
    try (var files = Files.list(results)) {
      assertTrue(files.findAny().isEmpty());
    }
  }

  @Test
  void composedReplayPreservesMarketSnapshotSequence(@TempDir Path results) {
    WATERMARKS.clear();
    RESULTS.clear();
    EVALUATED.set(0);
    var root = Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
    var application = TradingApplication.application();
    application.addPrimarySources(
        Set.of(ValidConfig.class, ObserverConfig.class, ResultObserverConfig.class));
    try (var context =
        application.run(
            "--trading.market-data.start=2026-01-15T14:30:00Z",
            "--trading.market-data.end=2026-01-15T14:35:00Z",
            "--trading.market-data.csv-path=" + root.resolve("bars.csv"),
            "--trading.market-data.instrument-metadata-path=" + root.resolve("instruments.yaml"),
            "--trading.market-data.calendar-path=" + root.resolve("calendar.yaml"),
            "--trading.market-data.contract-id=MNQ-SYNTHETIC",
            "--trading.market-data.timeframes=1m",
            "--trading.market-data.calendar-revision=2026-01",
            "--trading.market-data.results-directory=" + results)) {
      assertTrue(context.isActive());
    }
    var start = Instant.parse("2026-01-15T14:30:00Z");
    assertEquals(
        java.util.stream.IntStream.rangeClosed(1, 5)
            .mapToObj(i -> start.plusSeconds(i * 60L))
            .toList(),
        WATERMARKS);
    assertEquals(5, EVALUATED.get());
    assertEquals(5, RESULTS.size());
    assertEquals(OUTPUT, RESULTS.getFirst().getFirst().capabilityId());
    assertTrue(Files.exists(results.resolve("manifest.json")));
  }

  @Configuration(proxyBeanMethods = false)
  static class SourceConfig {
    @Bean
    BarSource source() {
      return () -> {
        OPENED.incrementAndGet();
        var end = Instant.parse("2026-01-01T00:01:00Z");
        return Stream.of(
            new CandleBar(
                "test",
                Timeframe.MINUTE_1,
                end.minusSeconds(60),
                end,
                end,
                0,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                1,
                false));
      };
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ValidConfig {
    @Bean
    AnalysisProviderFactory provider() {
      return factory("valid", OUTPUT, Set.of(), AnalysisApi.CURRENT);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ObserverConfig {
    @Bean
    MarketSnapshotListener observer() {
      return snapshot -> WATERMARKS.add(snapshot.watermark());
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ResultObserverConfig {
    @Bean
    AnalysisResultListener resultObserver() {
      return (snapshot, analysisResults) -> RESULTS.add(analysisResults);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class FailingConfig {
    @Bean
    AnalysisProviderFactory provider() {
      var descriptor =
          new AnalysisProviderDescriptor(
              "failing", "1", AnalysisApi.CURRENT, Set.of(OUTPUT), Set.of());
      return new AnalysisProviderFactory() {
        @Override
        public AnalysisProviderDescriptor descriptor() {
          return descriptor;
        }

        @Override
        public AnalysisInstance createInstance() {
          return (snapshot, inputs) -> {
            throw new IllegalStateException("failure fixture");
          };
        }
      };
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class DuplicateConfig {
    @Bean
    AnalysisProviderFactory first() {
      return factory("duplicate", OUTPUT, Set.of(), AnalysisApi.CURRENT);
    }

    @Bean
    AnalysisProviderFactory second() {
      return factory("duplicate", new CapabilityId("other"), Set.of(), AnalysisApi.CURRENT);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class IncompatibleConfig {
    @Bean
    AnalysisProviderFactory provider() {
      return factory("old", OUTPUT, Set.of(), "old");
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class MissingConfig {
    @Bean
    AnalysisProviderFactory provider() {
      return factory("missing", OUTPUT, Set.of(new CapabilityId("missing")), AnalysisApi.CURRENT);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class AmbiguousConfig {
    @Bean
    AnalysisProviderFactory first() {
      return factory("one", OUTPUT, Set.of(), AnalysisApi.CURRENT);
    }

    @Bean
    AnalysisProviderFactory second() {
      return factory("two", OUTPUT, Set.of(), AnalysisApi.CURRENT);
    }

    @Bean
    AnalysisProviderFactory consumer() {
      return factory("consumer", new CapabilityId("other"), Set.of(OUTPUT), AnalysisApi.CURRENT);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class CycleConfig {
    @Bean
    AnalysisProviderFactory first() {
      return factory("one", OUTPUT, Set.of(new CapabilityId("other")), AnalysisApi.CURRENT);
    }

    @Bean
    AnalysisProviderFactory second() {
      return factory("two", new CapabilityId("other"), Set.of(OUTPUT), AnalysisApi.CURRENT);
    }
  }

  private static AnalysisProviderFactory factory(
      String id, CapabilityId output, Set<CapabilityId> required, String api) {
    var descriptor = new AnalysisProviderDescriptor(id, "1", api, Set.of(output), required);
    return new AnalysisProviderFactory() {
      @Override
      public AnalysisProviderDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public AnalysisInstance createInstance() {
        return (snapshot, inputs) -> {
          EVALUATED.incrementAndGet();
          return List.of(
              AnalysisResult.ready(
                  output, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt()));
        };
      }
    };
  }
}
