package com.melg.trading.app.baseline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.strategies.TtfmProfileConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/**
 * Lightweight wiring check for the Spring composition (no Docker, no database): the baseline
 * configuration exposes a real {@link BaselineRunLifecycle} and {@link BaselineExperiment} bound to
 * the production {@link BacktestingEngine}, with E05/E08 strategy enablement intact.
 */
class BaselineConfigurationTest {

  @Test
  void baselineConfigurationWiresLifecycle() {
    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(
          BacktestingEngine.class, () -> new BacktestingEngine(new ReplayCoordinator()));
      context.register(BaselineConfiguration.class);
      context.refresh();

      BaselineRunLifecycle lifecycle = context.getBean(BaselineRunLifecycle.class);
      BaselineExperiment experiment = context.getBean(BaselineExperiment.class);
      assertNotNull(lifecycle);
      assertNotNull(experiment);
      assertEquals(
          List.of(TtfmProfileConfig.PROFILE_ID),
          experiment.enabledProfileIds(BaselineExperimentId.E05));
      assertEquals(List.of(), experiment.enabledProfileIds(BaselineExperimentId.E08));
    }
  }
}
