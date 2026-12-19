package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.SnapshotException;

/** Shared safe error mapping for roll selection helpers. */
final class RollSupport {
  private RollSupport() {}

  static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_ROLL_INVALID", reason);
  }
}
