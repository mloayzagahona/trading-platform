package com.melg.trading.app;

import com.melg.trading.marketdata.MarketDataInputException;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(TradingProperties.PREFIX)
record TradingProperties(@DefaultValue("BACKTEST") String mode) {
  static final String PREFIX = "trading";

  /** Root keys: the mode itself plus the four configuration namespaces. */
  static final List<String> KNOWN_KEYS =
      List.of("mode", "market-data", "backtesting", "strategies");

  TradingProperties {
    if (!"BACKTEST".equals(mode)) {
      throw MarketDataInputException.forProperty(
          "trading.mode", "Unsupported trading mode: " + mode + "; expected BACKTEST");
    }
  }
}
