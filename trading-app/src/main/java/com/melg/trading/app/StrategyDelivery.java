package com.melg.trading.app;

import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.strategy.ExposureView;
import com.melg.trading.core.strategy.StrategyArbiter;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.strategies.StrategyEngine;
import com.melg.trading.strategies.StrategyPlan;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;

/** Creates a fresh per-run strategy delivery listener from the validated plan. */
final class StrategyDelivery {
  private final StrategyPlan plan;
  private final StrategyArbiter arbiter;
  private final ObjectProvider<StrategyEvaluationListener> observers;
  private final ObjectProvider<ExposureView> exposureViews;

  StrategyDelivery(
      StrategyPlan plan,
      StrategyArbiter arbiter,
      ObjectProvider<StrategyEvaluationListener> observers,
      ObjectProvider<ExposureView> exposureViews) {
    this.plan = plan;
    this.arbiter = arbiter;
    this.observers = observers;
    this.exposureViews = exposureViews;
  }

  AnalysisBatchListener newListener() {
    var engine = new StrategyEngine(plan, arbiter);
    return batch -> {
      var input = new StrategyInput(batch.snapshot(), batch.results(), batch.evidence(), List.of());
      Set<String> exposed = exposureViews.getIfAvailable(() -> () -> Set.of()).exposedContracts();
      var evaluation = engine.evaluate(input, exposed);
      observers.orderedStream().forEach(observer -> observer.onStrategyEvaluated(evaluation));
    };
  }
}
