package com.melg.trading.app;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** Wires the production pinned TimescaleDB replay runner after database readiness. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "trading.profile", havingValue = TradingProperties.TIMESCALEDB)
class TimescaleReplayConfiguration {
  @Bean
  @Order(1)
  ApplicationRunner timescaleReplay(
      ObjectProvider<TimescaleReplayProperties> replayProperties,
      ObjectProvider<SnapshotRepository> repositories,
      ObjectProvider<BacktestingEngine> engine,
      Supplier<BacktestEvaluationPort> evaluationPorts,
      ObjectProvider<StrategyPlan> plan,
      ObjectProvider<JadeCapProfileConfig> jadeCap,
      ObjectProvider<InstrumentFacts> facts,
      ObjectProvider<BacktestingProperties> backtesting,
      ObjectProvider<YamlExchangeCalendar> calendar) {
    return args -> {
      TimescaleReplayProperties properties = replayProperties.getIfAvailable();
      if (properties == null) {
        return;
      }
      TimescaleReplayRunner runner =
          new TimescaleReplayRunner(
              engine.getObject(),
              evaluationPorts,
              () -> plan.getIfAvailable(StrategyPlan::empty),
              () -> jadeCap.getIfAvailable(),
              facts.getObject(),
              backtesting.getObject(),
              calendar.getObject(),
              properties);
      BacktestResult result = runner.execute(repositories.getObject());
      System.out.println("ReplayCompleted orders=" + result.orderCount());
      System.out.println("RunDirectory=" + result.runDirectory());
    };
  }
}
