package com.melg.trading.app;

import com.melg.trading.analysis.execution.AnalysisConsumer;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.MarketSnapshotListener;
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
      List<AnalysisResultListener> resultListeners) {
    var plan = new AnalysisProviderRegistry(analysisProviders).resolve();
    return () -> {
      var listeners = snapshotListeners.orderedStream().toList();
      MarketSnapshotListener publishSnapshot =
          snapshot -> listeners.forEach(listener -> listener.onSnapshot(snapshot));
      if (plan.providers().isEmpty()) {
        return publishSnapshot;
      }
      var analysis = new AnalysisConsumer(plan);
      return snapshot -> {
        publishSnapshot.onSnapshot(snapshot);
        var results = analysis.onSnapshot(snapshot);
        resultListeners.forEach(listener -> listener.onResults(snapshot, results));
      };
    };
  }
}
