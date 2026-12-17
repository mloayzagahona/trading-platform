package com.melg.trading.core.strategy;

import java.util.Set;

/** Read-only exposure view available to composition and arbitration. */
@FunctionalInterface
public interface ExposureView {
  Set<String> exposedContracts();
}
