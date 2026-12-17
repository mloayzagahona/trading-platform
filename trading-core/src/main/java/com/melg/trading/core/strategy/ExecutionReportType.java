package com.melg.trading.core.strategy;

/** Scripted execution feedback types consumed by strategy state transitions in P3. */
public enum ExecutionReportType {
  FULL_FILL,
  REJECTED,
  CANCEL_ACKNOWLEDGED,
  FLAT_CONFIRMED
}
