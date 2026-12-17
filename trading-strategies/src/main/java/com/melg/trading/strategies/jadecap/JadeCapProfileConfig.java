package com.melg.trading.strategies.jadecap;

import java.math.BigDecimal;
import java.util.Objects;

/** Validated settings for the independent JadeCap H1/M5 profile. */
public record JadeCapProfileConfig(
    String contractId, BigDecimal tickSize, int quantity, int lookback) {
  public static final String PROFILE_ID = "JADECAP_POC_H1_M5";
  public static final int DEFAULT_LOOKBACK = 12;

  public JadeCapProfileConfig {
    Objects.requireNonNull(contractId, "contractId");
    Objects.requireNonNull(tickSize, "tickSize");
    if (contractId.isBlank() || tickSize.signum() <= 0 || quantity <= 0 || lookback <= 0) {
      throw new IllegalArgumentException(
          "JadeCap requires a contract, positive tick, quantity and lookback");
    }
  }
}
