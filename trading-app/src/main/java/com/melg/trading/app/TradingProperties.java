package com.melg.trading.app;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(TradingProperties.PREFIX)
record TradingProperties(@DefaultValue("BACKTEST") String mode) {
  static final String PREFIX = "trading";

  TradingProperties {
    if (!"BACKTEST".equals(mode)) {
      throw new IllegalArgumentException(
          "Unsupported trading mode: " + mode + "; expected BACKTEST");
    }
  }
}
