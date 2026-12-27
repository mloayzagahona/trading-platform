package com.melg.trading.app.baseline;

import com.melg.trading.backtesting.warmup.WarmupRequest;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import java.util.Objects;

/** Immutable input bundle for one baseline run: frozen config, replay request, warmup request. */
public record BaselineRequest(
    FrozenEvaluationConfig frozenConfig,
    BacktestRequest backtestRequest,
    WarmupRequest warmupRequest,
    BarSource barSource,
    BarAggregation aggregation,
    BacktestEvaluationPort evaluationPort) {
  public BaselineRequest {
    Objects.requireNonNull(frozenConfig, "frozenConfig");
    Objects.requireNonNull(backtestRequest, "backtestRequest");
    Objects.requireNonNull(warmupRequest, "warmupRequest");
    Objects.requireNonNull(barSource, "barSource");
    Objects.requireNonNull(aggregation, "aggregation");
    Objects.requireNonNull(evaluationPort, "evaluationPort");
  }
}
