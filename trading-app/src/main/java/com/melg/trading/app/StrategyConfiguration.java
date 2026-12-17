package com.melg.trading.app;

import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.ExposureView;
import com.melg.trading.core.strategy.StrategyArbiter;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.SameWatermarkArbiter;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.StrategyPlanValidator;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Composes the strategy plan and delivery seam from registered factories and configuration. */
@Configuration(proxyBeanMethods = false)
class StrategyConfiguration {
  @Bean
  StrategyPlan strategyPlan(
      ObjectProvider<StrategyProperties> properties,
      List<StrategyProviderFactory> strategyFactories,
      List<AnalysisProviderFactory> analysisFactories,
      ObjectProvider<TradingSessionCalendar> calendars,
      ObjectProvider<InstrumentFacts> instrumentFacts,
      ObjectProvider<BacktestingProperties> backtestingProperties) {
    StrategyProperties config = properties.getIfAvailable(StrategyProperties::empty);
    TradingSessionCalendar calendar = calendars.getIfAvailable();
    BacktestingProperties backtesting = backtestingProperties.getIfAvailable();
    List<AnalysisProviderFactory> effectiveAnalysis =
        InstalledProviders.analysisProviders(
            analysisFactories, calendar, config.enabledProfileIds());
    List<StrategyProviderFactory> effectiveStrategies =
        InstalledProviders.strategyFactories(
            strategyFactories,
            calendar,
            config.enabledProfileIds(),
            instrumentFacts.getIfAvailable(),
            backtesting == null ? null : backtesting.toConfiguration());
    var analysisPlan = new AnalysisProviderRegistry(effectiveAnalysis).resolve();
    List<AnalysisProviderDescriptor> descriptors =
        analysisPlan.providers().stream().map(AnalysisProviderFactory::descriptor).toList();
    return new StrategyPlanValidator()
        .validate(effectiveStrategies, config.enabledProfileIds(), descriptors);
  }

  @Bean
  StrategyArbiter strategyArbiter() {
    return new SameWatermarkArbiter();
  }

  @Bean
  StrategyDelivery strategyDelivery(
      StrategyPlan plan,
      StrategyArbiter arbiter,
      ObjectProvider<StrategyEvaluationListener> observers,
      ObjectProvider<ExposureView> exposureViews) {
    return new StrategyDelivery(plan, arbiter, observers, exposureViews);
  }
}
