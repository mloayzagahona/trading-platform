package com.melg.trading.app;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Composes snapshot and analysis result Observers for each replay. */
@Configuration(proxyBeanMethods = false)
class ReplaySnapshotConfiguration {
  @Bean
  Supplier<MarketSnapshotListener> replaySnapshotListeners(
      ObjectProvider<MarketSnapshotListener> snapshotListeners,
      List<AnalysisProviderFactory> analysisProviders,
      List<AnalysisResultListener> resultListeners,
      List<AnalysisBatchListener> batchListeners,
      ObjectProvider<StrategyDelivery> strategyDelivery,
      ObjectProvider<StrategyProperties> strategyProperties,
      ObjectProvider<TradingSessionCalendar> calendars) {
    List<AnalysisProviderFactory> effectiveAnalysis =
        effectiveAnalysisProviders(analysisProviders, strategyProperties, calendars);
    var plan = new AnalysisProviderRegistry(effectiveAnalysis).resolve();
    return () -> {
      var listeners = snapshotListeners.orderedStream().toList();
      var analysis = new AnalysisConsumer(plan);
      StrategyDelivery delivery = strategyDelivery.getIfAvailable();
      AnalysisBatchListener strategyListener = delivery == null ? null : delivery.newListener();
      return snapshot -> {
        listeners.forEach(listener -> listener.onSnapshot(snapshot));
        var batch = analysis.process(snapshot);
        resultListeners.forEach(listener -> listener.onResults(snapshot, batch.results()));
        batchListeners.forEach(listener -> listener.onBatch(batch));
        if (strategyListener != null) {
          strategyListener.onBatch(batch);
        }
      };
    };
  }

  @Bean
  Supplier<BacktestEvaluationPort> backtestEvaluationPorts(
      ObjectProvider<MarketSnapshotListener> snapshotListeners,
      List<AnalysisProviderFactory> analysisProviders,
      List<AnalysisResultListener> resultListeners,
      List<AnalysisBatchListener> batchListeners,
      ObjectProvider<StrategyDelivery> strategyDelivery,
      ObjectProvider<StrategyProperties> strategyProperties,
      ObjectProvider<TradingSessionCalendar> calendars) {
    List<AnalysisProviderFactory> effectiveAnalysis =
        effectiveAnalysisProviders(analysisProviders, strategyProperties, calendars);
    var plan = new AnalysisProviderRegistry(effectiveAnalysis).resolve();
    return () -> {
      var listeners = snapshotListeners.orderedStream().toList();
      var analysis = new AnalysisConsumer(plan);
      StrategyDelivery delivery = strategyDelivery.getIfAvailable();
      StrategyDelivery.RunEvaluator evaluator = delivery == null ? null : delivery.newEvaluator();
      return new BacktestEvaluationPort() {
        @Override
        public void onSnapshot(MarketSnapshot snapshot) {
          listeners.forEach(listener -> listener.onSnapshot(snapshot));
        }

        @Override
        public AnalysisBatch analyze(MarketSnapshot snapshot) {
          var batch = analysis.process(snapshot);
          resultListeners.forEach(listener -> listener.onResults(snapshot, batch.results()));
          batchListeners.forEach(listener -> listener.onBatch(batch));
          return batch;
        }

        @Override
        public StrategyEvaluationBatch evaluateStrategies(
            AnalysisBatch batch, List<ExecutionReport> reports, Set<String> exposedContracts) {
          return evaluateStrategies(batch, reports, exposedContracts, false);
        }

        @Override
        public StrategyEvaluationBatch evaluateStrategies(
            AnalysisBatch batch,
            List<ExecutionReport> reports,
            Set<String> exposedContracts,
            boolean warmup) {
          if (evaluator == null) {
            return new StrategyEvaluationBatch(
                batch.snapshot().watermark(),
                List.of(),
                new ArbitrationResult(List.of()),
                List.of());
          }
          var input =
              new StrategyInput(
                  batch.snapshot(), batch.results(), batch.evidence(), reports, warmup);
          return evaluator.evaluate(input, exposedContracts);
        }
      };
    };
  }

  private static List<AnalysisProviderFactory> effectiveAnalysisProviders(
      List<AnalysisProviderFactory> analysisProviders,
      ObjectProvider<StrategyProperties> strategyProperties,
      ObjectProvider<TradingSessionCalendar> calendars) {
    StrategyProperties config = strategyProperties.getIfAvailable(StrategyProperties::empty);
    return InstalledProviders.analysisProviders(
        analysisProviders, calendars.getIfAvailable(), config.enabledProfileIds());
  }
}
