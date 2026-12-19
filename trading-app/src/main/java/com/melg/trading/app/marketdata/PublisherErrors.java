package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.MarketDataInputException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe error mapping and rollback helpers for snapshot publication. */
final class PublisherErrors {
  private static final Pattern DB_CATEGORY = Pattern.compile("\\bDB_[A-Za-z_]+\\b");

  private PublisherErrors() {}

  static SnapshotException mapSql(SQLException exception) {
    String state = exception.getSQLState();
    if ("MD001".equals(state)) {
      return new SnapshotException("MD_PUBLICATION_CONFLICT", "publication request conflict");
    }
    if ("MD002".equals(state)) {
      return new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot unavailable");
    }
    if ("MD003".equals(state)) {
      return new SnapshotException("MD_SNAPSHOT_INVALID", "publication evidence invalid");
    }
    return null;
  }

  static String dbCategory(MarketDataInputException exception) {
    Matcher matcher =
        DB_CATEGORY.matcher(exception.getMessage() == null ? "" : exception.getMessage());
    return matcher.find() ? matcher.group() : "DB_UNREACHABLE";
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
