package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;

/** Classifies input via trusted metadata, without evaluating caller labels or opening data. */
@FunctionalInterface
public interface InputOriginVerifier {
  enum Origin {
    SYNTHETIC,
    LICENSED,
    UNKNOWN
  }

  Origin verify(AccessScope scope);
}
