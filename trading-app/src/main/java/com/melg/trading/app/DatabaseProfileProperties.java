package com.melg.trading.app;

import com.melg.trading.marketdata.MarketDataInputException;
import java.util.List;

/** Non-secret settings for a single local operational identity. */
record DatabaseProfileProperties(String host, int port, String name, String role) {
  static final String PREFIX = "trading.database";
  static final String READER = "market_data_reader";
  static final String WRITER = "market_data_writer";
  static final List<String> KNOWN_KEYS = List.of("host", "port", "name", "role");

  void validate() {
    if (!"127.0.0.1".equals(host) && !"::1".equals(host)) {
      throw failure("DB_ENDPOINT_NOT_LOCAL", "use a loopback IP literal");
    }
    if (port < 1 || port > 65_535 || name == null || !name.matches("[a-zA-Z0-9_]{1,63}")) {
      throw failure("DB_UNREACHABLE", "provide a valid database name and TCP port");
    }
    if (!READER.equals(role) && !WRITER.equals(role)) {
      throw failure("DB_ROLE", "select a reader or writer operational role");
    }
  }

  static MarketDataInputException failure(String category, String reason) {
    return MarketDataInputException.forProperty(PREFIX, category + ": " + reason);
  }
}
