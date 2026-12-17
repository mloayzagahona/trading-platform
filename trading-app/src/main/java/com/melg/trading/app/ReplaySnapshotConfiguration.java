package com.melg.trading.app;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResultListener;
import java.util.List;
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
      ObjectProvider<StrategyDelivery> strategyDelivery) {
    var plan = new AnalysisProviderRegistry(analysisProviders).resolve();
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
}
