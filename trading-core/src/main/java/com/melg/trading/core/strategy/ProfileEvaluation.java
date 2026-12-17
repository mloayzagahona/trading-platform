package com.melg.trading.core.strategy;

import java.util.Objects;

/** One enabled profile's observable evaluation at a watermark. */
public record ProfileEvaluation(String profileId, StrategyOutcome outcome) {
  public ProfileEvaluation {
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(outcome, "outcome");
  }
}
