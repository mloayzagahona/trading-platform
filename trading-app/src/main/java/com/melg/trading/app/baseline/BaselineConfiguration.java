package com.melg.trading.app.baseline;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.warmup.WarmupReadiness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring composition for the frozen-November baseline harness (trading-app only): binds the
 * baseline lifecycle and experiment to the production {@link BacktestingEngine}, {@link
 * WarmupReadiness}, and the default input validator. Lean by design — no application runner is
 * triggered here.
 */
@Configuration(proxyBeanMethods = false)
class BaselineConfiguration {

  @Bean
  BaselineRunLifecycle baselineRunLifecycle(ObjectProvider<BacktestingEngine> engine) {
    BacktestingEngine backtestingEngine = engine.getObject();
    return new BaselineRunLifecycle(
        BaselineRunLifecycle::validateInputs,
        new WarmupReadiness()::evaluate,
        backtestingEngine::execute);
  }

  @Bean
  BaselineExperiment baselineExperiment(BaselineRunLifecycle lifecycle) {
    return new BaselineExperiment(lifecycle);
  }
}
