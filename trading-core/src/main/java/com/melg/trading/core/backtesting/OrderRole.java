package com.melg.trading.core.backtesting;

/** Role of a simulated order in the entry and protection lifecycle. */
public enum OrderRole {
  ENTRY,
  PROTECTIVE_STOP,
  PROTECTIVE_TARGET,
  EXIT
}
