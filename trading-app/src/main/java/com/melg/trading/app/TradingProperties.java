package com.melg.trading.app;

import com.melg.trading.marketdata.MarketDataInputException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(TradingProperties.PREFIX)
record TradingProperties(@DefaultValue("BACKTEST") String mode) {
  static final String PREFIX = "trading";

  TradingProperties {
    if (!"BACKTEST".equals(mode)) {
      throw MarketDataInputException.forProperty(
          "trading.mode", "Unsupported trading mode: " + mode + "; expected BACKTEST");
    }
  }
}
