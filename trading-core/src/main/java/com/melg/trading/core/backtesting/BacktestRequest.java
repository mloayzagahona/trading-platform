package com.melg.trading.core.backtesting;

import java.nio.file.Path;
import java.util.Objects;

/** Immutable input to one P4 backtest run. */
public record BacktestRequest(
    BacktestConfiguration configuration,
    InstrumentFacts instrument,
    InputIdentities inputIdentities,
    String semanticConfiguration,
    RunProvenance provenance,
    Path resultsParent) {
  public BacktestRequest {
    Objects.requireNonNull(configuration, "configuration");
    Objects.requireNonNull(instrument, "instrument");
    Objects.requireNonNull(inputIdentities, "inputIdentities");
    Objects.requireNonNull(semanticConfiguration, "semanticConfiguration");
    if (semanticConfiguration.isBlank()) {
      throw new IllegalArgumentException("semanticConfiguration must not be blank");
    }
    Objects.requireNonNull(provenance, "provenance");
    Objects.requireNonNull(resultsParent, "resultsParent");
  }
}
