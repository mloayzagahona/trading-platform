package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.MarketDataInputException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe error mapping and rollback helpers for roll preparation. */
final class RollPreparationErrors {
  private static final Pattern DB_CATEGORY = Pattern.compile("\\bDB_[A-Za-z_]+\\b");

  private RollPreparationErrors() {}

  static SnapshotException sqlFailure(SQLException exception) {
    String state = exception.getSQLState() == null ? "" : exception.getSQLState();
    if (state.startsWith("22") || state.startsWith("23") || "55000".equals(state)) {
      return invalid("roll preparation conflict or invalid value");
    }
    return new SnapshotException("DB_UNREACHABLE", "database unavailable");
  }

  static String dbCategory(MarketDataInputException exception) {
    Matcher matcher =
        DB_CATEGORY.matcher(exception.getMessage() == null ? "" : exception.getMessage());
    return matcher.find() ? matcher.group() : "DB_UNREACHABLE";
  }

  static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_ROLL_INVALID", reason);
  }

  static void rollback(Connection connection) {
    try {
      if (!connection.getAutoCommit() && !connection.isClosed()) {
        connection.rollback();
      }
    } catch (SQLException ignored) {
      // best effort
    }
  }
}
