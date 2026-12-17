package com.melg.trading.core.strategy;

/** Factory for isolated per-run strategy instances. */
public interface StrategyProviderFactory {
  StrategyProfileDescriptor descriptor();

  StrategyInstance createInstance();
}
