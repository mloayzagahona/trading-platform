package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import com.melg.trading.strategies.jadecap.JadeCapStrategyProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;

/** Runs the real P5 composition with controlled Spring provider injection order. */
record P5CombinedReplayFixture(Path temporary) {
  static final Path P4 = Path.of("../data/synthetic/p4-replay").toAbsolutePath().normalize();
  static final Instant CONFLICT = Instant.parse("2026-03-09T14:00:00Z");
  static final String TTFM = TtfmProfileConfig.PROFILE_ID;
  static final String JADECAP = JadeCapProfileConfig.PROFILE_ID;
  static final String BOTH = TTFM + "," + JADECAP;

  Combined replay(
      String name, Path bars, String profiles, boolean reversed, boolean disabledJadeCap)
      throws IOException {
    Path directory = Files.createDirectory(temporary.resolve(name));
    var batches = new ArrayList<StrategyEvaluationBatch>();
    var evidence = new ArrayList<EvidenceResult>();
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      var beans = (DefaultListableBeanFactory) context.getBeanFactory();
      if (reversed) {
        registerTtfmFirst(beans);
      } else if (disabledJadeCap) {
        registerDisabledJadeCap(beans);
      }
      StrategyEvaluationListener observer =
          batch -> {
            if (CONFLICT.equals(batch.watermark())) {
              batches.add(batch);
            }
          };
      AnalysisBatchListener analysis = batch -> evidence.addAll(batch.evidence());
      beans.registerSingleton("p5CombinedObserver", observer);
      beans.registerSingleton("p5CombinedAnalysisObserver", analysis);
    });
    var args =
        P5ReplayFixture.arguments(
            directory,
            reversed ? JADECAP + "," + TTFM : profiles,
            "2026-02-01T23:00:00Z",
            "2026-03-09T14:02:00Z",
            bars,
            P4.resolve("calendar.yaml"),
            "MNQ-P4-SYNTHETIC-v1");
    try (var context = app.run(args)) {
      var plan = context.getBean(StrategyPlan.class);
      var calendar = context.getBean(TradingSessionCalendar.class);
      var enabledIds = context.getBean(StrategyProperties.class).enabledProfileIds();
      var analysisFactories =
          context.getBeanProvider(AnalysisProviderFactory.class).orderedStream().toList();
      var strategyFactories =
          context.getBeanProvider(StrategyProviderFactory.class).orderedStream().toList();
      var registeredAnalysisOrder =
          analysisFactories.stream().map(factory -> factory.descriptor().providerId()).toList();
      var registeredStrategyOrder =
          strategyFactories.stream().map(factory -> factory.descriptor().profileId()).toList();
      var effectiveAnalysisOrder =
          InstalledProviders.analysisProviders(analysisFactories, calendar, enabledIds).stream()
              .map(factory -> factory.descriptor().providerId())
              .toList();
      var effectiveStrategyOrder =
          InstalledProviders.strategyFactories(strategyFactories, calendar, enabledIds).stream()
              .map(factory -> factory.descriptor().profileId())
              .toList();
      if (profiles.equals(BOTH)) {
        // Forward composition uses production auto-install: JadeCapInstallation registers JadeCap
        // and InstalledProviders appends TTFM, so only JadeCap is explicitly registered. Reversed
        // composition registers TTFM through the test initializer (sorted first) before
        // auto-installed JadeCap, forcing the reverse order through the same composition seam.
        assertEquals(
            reversed
                ? List.of(TtfmDetectorProvider.PROVIDER_ID, JadeCapAnalysisProvider.PROVIDER_ID)
                : List.of(JadeCapAnalysisProvider.PROVIDER_ID),
            registeredAnalysisOrder);
        assertEquals(reversed ? List.of(TTFM, JADECAP) : List.of(JADECAP), registeredStrategyOrder);
        assertEquals(
            reversed
                ? List.of(TtfmDetectorProvider.PROVIDER_ID, JadeCapAnalysisProvider.PROVIDER_ID)
                : List.of(JadeCapAnalysisProvider.PROVIDER_ID, TtfmDetectorProvider.PROVIDER_ID),
            effectiveAnalysisOrder);
        assertEquals(
            reversed ? List.of(TTFM, JADECAP) : List.of(JADECAP, TTFM), effectiveStrategyOrder);
      }
      var priorities =
          plan.strategies().stream()
              .collect(
                  Collectors.toMap(
                      enabled -> enabled.descriptor().profileId(),
                      enabled -> enabled.descriptor().priority()));
      assertEquals(1, batches.size());
      return new Combined(
          directory.resolve("run-0001"),
          batches.getFirst(),
          priorities,
          List.copyOf(evidence),
          plan.capabilityBindings(),
          registeredAnalysisOrder,
          registeredStrategyOrder,
          effectiveAnalysisOrder,
          effectiveStrategyOrder);
    }
  }

  private static void registerTtfmFirst(DefaultListableBeanFactory beans) {
    var calendar = beans.getBean(TradingSessionCalendar.class);
    var instrument = beans.getBean(InstrumentFacts.class);
    var backtest = beans.getBean(BacktestingProperties.class).toConfiguration();
    beans.registerSingleton("p5TtfmDetector", new TtfmDetectorProvider(calendar));
    beans.registerSingleton(
        "p5TtfmProvider",
        new TtfmStrategyProvider(
            TtfmProfileConfig.forInstrument(
                TTFM, instrument.contractId(), instrument.tickSize(), backtest.quantity()),
            calendar));
    beans.setDependencyComparator(
        new AnnotationAwareOrderComparator() {
          @Override
          protected Integer findOrder(Object bean) {
            if (bean instanceof TtfmDetectorProvider || bean instanceof TtfmStrategyProvider) {
              return -1;
            }
            return super.findOrder(bean);
          }
        });
  }

  private static void registerDisabledJadeCap(DefaultListableBeanFactory beans) {
    var instrument = beans.getBean(InstrumentFacts.class);
    var profile = new JadeCapProfileConfig(instrument.contractId(), instrument.tickSize(), 1, 12);
    beans.registerSingleton(
        "p5DisabledJadeCap",
        new JadeCapStrategyProvider(
            profile,
            beans.getBean(TradingSessionCalendar.class),
            beans.getBean(ExchangeCalendar.class),
            JadeCapAnalysisProvider.OUTSIDE,
            JadeCapAnalysisProvider.LOCATION_EQ));
  }

  Path variant(String name, UnaryOperator<String> override) throws IOException {
    Path file = temporary.resolve(name);
    var rows = Files.readAllLines(P4.resolve("bars.csv"));
    var transformed = rows.stream().map(override).toList();
    assertFalse(rows.equals(transformed));
    Files.write(file, transformed);
    return file;
  }

  record Combined(
      Path directory,
      StrategyEvaluationBatch batch,
      Map<String, Integer> priorities,
      List<EvidenceResult> evidence,
      Map<String, String> bindings,
      List<String> registeredAnalysisOrder,
      List<String> registeredStrategyOrder,
      List<String> effectiveAnalysisOrder,
      List<String> effectiveStrategyOrder) {}
}
