package com.melg.trading.core.backtesting;

/** Terminal or working state of a simulated order. */
public enum OrderStatus {
  PENDING,
  ACTIVE,
  FILLED,
  CANCELLED,
  EXPIRED,
  CANCELLED_ON_FLAT,
  CANCELLED_END_OF_DATA
}
