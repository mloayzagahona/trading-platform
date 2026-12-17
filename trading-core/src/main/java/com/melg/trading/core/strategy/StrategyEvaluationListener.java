package com.melg.trading.core.strategy;

/** Observer receiving each completed strategy evaluation wave. */
@FunctionalInterface
public interface StrategyEvaluationListener {
  void onStrategyEvaluated(StrategyEvaluationBatch batch);
}
