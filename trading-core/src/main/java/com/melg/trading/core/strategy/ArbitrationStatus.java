package com.melg.trading.core.strategy;

/** Outcome of arbitrating one candidate intention. */
public enum ArbitrationStatus {
  SELECTED,
  REJECTED_OPPOSING_BATCH,
  REJECTED_EXPOSURE,
  REJECTED_PRIORITY
}
