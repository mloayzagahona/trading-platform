package com.melg.trading.strategies;

import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import java.util.Objects;

/** One validated enabled strategy profile and its factory. */
public record EnabledStrategy(
    StrategyProfileDescriptor descriptor, StrategyProviderFactory factory) {
  public EnabledStrategy {
    Objects.requireNonNull(descriptor, "descriptor");
    Objects.requireNonNull(factory, "factory");
  }
}
