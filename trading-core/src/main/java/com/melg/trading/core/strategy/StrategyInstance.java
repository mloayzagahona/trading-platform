package com.melg.trading.core.strategy;

/** Per-run strategy state evaluated once per delivered snapshot after analysis. */
@FunctionalInterface
public interface StrategyInstance {
  StrategyOutcome onSnapshot(StrategyInput input);
}
