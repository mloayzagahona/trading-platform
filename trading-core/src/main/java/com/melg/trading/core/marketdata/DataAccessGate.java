package com.melg.trading.core.marketdata;

import java.time.Instant;

/** Checks permission before a caller initiates the protected market-data operation. */
@FunctionalInterface
public interface DataAccessGate {
  void require(AccessScope scope, Instant now);
}
