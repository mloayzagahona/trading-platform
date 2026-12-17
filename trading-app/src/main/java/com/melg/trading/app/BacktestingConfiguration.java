package com.melg.trading.app;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.ReplayCoordinator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring composition bean for the P4 backtesting engine. */
@Configuration(proxyBeanMethods = false)
class BacktestingConfiguration {
  @Bean
  BacktestingEngine backtestingEngine(ReplayCoordinator coordinator) {
    return new BacktestingEngine(coordinator);
  }
}
