package com.melg.trading.core.strategy;

/** Observable strategy lifecycle states for the restricted TTFM profile. */
public enum StrategyState {
  IDLE,
  BIAS_CONFIRMED,
  WICK_MONITORING,
  WICK_CONFIRMED,
  PROFILE_MONITORING,
  CONTINUATION_CONFIRMED,
  ENTRY_ARMED,
  CANCEL_PENDING,
  IN_TRADE,
  EXIT_PENDING,
  DONE,
  STOOD_DOWN
}
