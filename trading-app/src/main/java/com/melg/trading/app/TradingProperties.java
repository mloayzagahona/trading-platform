package com.melg.trading.app;

import com.melg.trading.marketdata.MarketDataInputException;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(TradingProperties.PREFIX)
record TradingProperties(
    @DefaultValue("BACKTEST") String mode, @DefaultValue("offline") String profile) {
  static final String PREFIX = "trading";
  static final String OFFLINE = "offline";
  static final String TIMESCALEDB = "timescaledb";

  static final List<String> KNOWN_KEYS =
      List.of(
          "mode",
          "profile",
          "database",
          "market-data",
          "replay",
          "backtesting",
          "strategies",
          "tp-m1");

  TradingProperties {
    if (!"BACKTEST".equals(mode)) {
      throw MarketDataInputException.forProperty(
          "trading.mode", "Unsupported trading mode: " + mode + "; expected BACKTEST");
    }
    if (!OFFLINE.equals(profile) && !TIMESCALEDB.equals(profile)) {
      throw MarketDataInputException.forProperty(
          "trading.profile", "expected offline or timescaledb");
    }
  }
}
