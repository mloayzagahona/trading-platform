package com.melg.trading.app;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.strategies.SameWatermarkArbiter;
import com.melg.trading.strategies.StrategyEngine;
import com.melg.trading.strategies.StrategyPlanValidator;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/** In-process P1/P2/P3 replay harness for focused fixture and prefix-invariance tests. */
final class P3ReplayHarness {
  static final Path FIXTURE = Path.of("../data/synthetic/p3-ttfm").toAbsolutePath().normalize();
  static final String PROFILE = TtfmProfileConfig.PROFILE_ID;
  private static final BigDecimal TICK = new BigDecimal("0.25");

  private P3ReplayHarness() {}

  static List<StrategyEvaluationBatch> replay(
      String csvName,
      Instant end,
      Map<Instant, UnaryOperator<CandleBar>> overrides,
      Map<Instant, List<ExecutionReport>> reportsByWatermark) {
    return replay(csvName, end, overrides, reportsByWatermark, List.of(), List.of(PROFILE));
  }

  static List<StrategyEvaluationBatch> replay(
      String csvName,
      Instant end,
      Map<Instant, UnaryOperator<CandleBar>> overrides,
      Map<Instant, List<ExecutionReport>> reportsByWatermark,
      Instant evaluationStart) {
    return replay(
        csvName, end, overrides, reportsByWatermark, List.of(), List.of(PROFILE), evaluationStart);
  }

  static List<StrategyEvaluationBatch> replay(
      String csvName,
      Instant end,
      Map<Instant, UnaryOperator<CandleBar>> overrides,
      Map<Instant, List<ExecutionReport>> reportsByWatermark,
      List<com.melg.trading.core.strategy.StrategyProviderFactory> extraStrategies,
      List<String> enabledProfileIds) {
    return replay(
        csvName, end, overrides, reportsByWatermark, extraStrategies, enabledProfileIds, null);
  }

  private static List<StrategyEvaluationBatch> replay(
      String csvName,
      Instant end,
      Map<Instant, UnaryOperator<CandleBar>> overrides,
      Map<Instant, List<ExecutionReport>> reportsByWatermark,
      List<com.melg.trading.core.strategy.StrategyProviderFactory> extraStrategies,
      List<String> enabledProfileIds,
      Instant evaluationStart) {
    var calendar = new P3FixtureSessionCalendar(FIXTURE.resolve("calendar.yaml"));
    var strategyFactories = new ArrayList<com.melg.trading.core.strategy.StrategyProviderFactory>();
    strategyFactories.add(new TtfmStrategyProvider(TtfmProfileConfig.defaults(PROFILE), calendar));
    strategyFactories.addAll(extraStrategies);
    return replayWithStrategyFactories(
        csvName,
        end,
        overrides,
        reportsByWatermark,
        strategyFactories,
        enabledProfileIds,
        evaluationStart);
  }

  static List<StrategyEvaluationBatch> replayWithStrategyFactories(
      String csvName,
      Instant end,
      List<com.melg.trading.core.strategy.StrategyProviderFactory> strategyFactories,
      List<String> enabledProfileIds) {
    return replayWithStrategyFactories(
        csvName, end, Map.of(), Map.of(), strategyFactories, enabledProfileIds, null);
  }

  private static List<StrategyEvaluationBatch> replayWithStrategyFactories(
      String csvName,
      Instant end,
      Map<Instant, UnaryOperator<CandleBar>> overrides,
      Map<Instant, List<ExecutionReport>> reportsByWatermark,
      List<com.melg.trading.core.strategy.StrategyProviderFactory> strategyFactories,
      List<String> enabledProfileIds,
      Instant evaluationStart) {
    var calendar = new P3FixtureSessionCalendar(FIXTURE.resolve("calendar.yaml"));
    var yaml = CalendarLoader.load(FIXTURE.resolve("calendar.yaml"));
    BarSource source =
        () ->
            new CsvBarSource(FIXTURE.resolve(csvName), "MNQ-SYNTHETIC", TICK)
                .open()
                .map(bar -> {
                  var override = overrides.get(bar.end());
                  return override == null ? bar : override.apply(bar);
                });
    var aggregator =
        new SessionBarAggregator(
            yaml,
            List.of(
                Timeframe.MINUTE_1,
                Timeframe.MINUTE_15,
                Timeframe.HOUR_1,
                Timeframe.HOUR_4,
                Timeframe.DAY_1),
            new ReplayRange(Instant.parse("2026-02-01T23:00:00Z"), end));
    var detectorProvider = new TtfmDetectorProvider(calendar);
    var consumer =
        new AnalysisConsumer(new AnalysisProviderRegistry(List.of(detectorProvider)).resolve());
    var plan =
        new StrategyPlanValidator()
            .validate(strategyFactories, enabledProfileIds, List.of(detectorProvider.descriptor()));
    var engine = new StrategyEngine(plan, new SameWatermarkArbiter());
    var batches = new ArrayList<StrategyEvaluationBatch>();
    Instant replayTime = Instant.MIN;
    Instant lastWatermark = Instant.MIN;
    try (var bars = source.open()) {
      var iterator = bars.iterator();
      while (iterator.hasNext()) {
        CandleBar bar = iterator.next();
        if (bar.availableAt().isAfter(replayTime)) {
          replayTime = bar.availableAt();
        }
        List<CandleBar> closed = aggregator.accept(bar);
        if (!closed.isEmpty()) {
          MarketSnapshot snapshot =
              MarketSnapshot.forReplay(replayTime, closed.stream().map(BarClosed::new).toList());
          if (!snapshot.watermark().isAfter(lastWatermark)) {
            throw new IllegalStateException("non-increasing watermark");
          }
          replayTime = snapshot.publishedAt();
          lastWatermark = snapshot.watermark();
          var batch = consumer.process(snapshot);
          var reports = reportsByWatermark.getOrDefault(snapshot.watermark(), List.of());
          boolean warmup =
              evaluationStart != null && snapshot.watermark().isBefore(evaluationStart);
          var input =
              new StrategyInput(snapshot, batch.results(), batch.evidence(), reports, warmup);
          batches.add(engine.evaluate(input, Set.of()));
        }
      }
    }
    aggregator.finish();
    return batches;
  }

  static List<StrategyEvaluationBatch> replay(String csvName, Instant end) {
    return replay(csvName, end, Map.of(), Map.of());
  }

  static CandleBar withHigh(CandleBar bar, String high) {
    return new CandleBar(
        bar.contractId(),
        bar.timeframe(),
        bar.start(),
        bar.end(),
        bar.availableAt(),
        bar.sourceSequence(),
        bar.open(),
        new BigDecimal(high),
        bar.low(),
        bar.close(),
        bar.volume(),
        bar.truncated());
  }

  static CandleBar withHighClose(CandleBar bar, String high, String close) {
    return new CandleBar(
        bar.contractId(),
        bar.timeframe(),
        bar.start(),
        bar.end(),
        bar.availableAt(),
        bar.sourceSequence(),
        bar.open(),
        new BigDecimal(high),
        bar.low(),
        new BigDecimal(close),
        bar.volume(),
        bar.truncated());
  }

  static CandleBar withClose(CandleBar bar, String close, String low) {
    return new CandleBar(
        bar.contractId(),
        bar.timeframe(),
        bar.start(),
        bar.end(),
        bar.availableAt(),
        bar.sourceSequence(),
        bar.open(),
        bar.high(),
        new BigDecimal(low),
        new BigDecimal(close),
        bar.volume(),
        bar.truncated());
  }

  static TradingSessionCalendar calendar() {
    return new P3FixtureSessionCalendar(FIXTURE.resolve("calendar.yaml"));
  }
}
