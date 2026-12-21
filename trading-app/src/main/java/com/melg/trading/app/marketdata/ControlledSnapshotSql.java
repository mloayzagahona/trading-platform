package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;

/** JDBC adapter over the migrator-owned published-only reader interface. */
final class ControlledSnapshotSql {
  static SnapshotException readFailure(SQLException failure, String reason) {
    if ("MD006".equals(failure.getSQLState())) {
      return new SnapshotException("DATA_ACCESS_DENIED", "snapshot access suspended");
    }
    if ("MD007".equals(failure.getSQLState())) {
      return new SnapshotException(
          "MD_SNAPSHOT_UNAVAILABLE", "snapshot reads require read committed isolation");
    }
    return new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", reason);
  }

  String currentSnapshotId(Connection connection, String profileId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.current_snapshot_id(?)")) {
      statement.setString(1, profileId);
      try (ResultSet rs = statement.executeQuery()) {
        return rs.next() ? rs.getString(1) : null;
      }
    }
  }

  String metadataJson(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.snapshot_metadata(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        return rs.next() ? rs.getString(1) : null;
      }
    }
  }

  BarsCursor bars(
      Connection connection,
      String uuid,
      String contractId,
      MarketFrame frame,
      Instant startInclusive,
      Instant endExclusive)
      throws SQLException {
    PreparedStatement statement =
        connection.prepareStatement(
            """
            SELECT contract_id, frame, bar_start, actual_end, availability, open, high, low,
                   close, volume, dollar_volume, trade_count, trading_date, week_monday,
                   expected_trading_minutes, observed_minutes, verified_no_trade_minutes,
                   scheduled_closure_minutes, unknown_minutes, quality, root, eligible,
                   eligibility_reason, decision_reference
            FROM market_data.snapshot_bars(
                ?::uuid, ?, ?, ?::timestamptz, ?::timestamptz)
            """);
    try {
      statement.setString(1, uuid);
      statement.setString(2, contractId);
      statement.setString(3, frame.name());
      statement.setString(4, startInclusive.toString());
      statement.setString(5, endExclusive.toString());
      statement.setFetchSize(100);
      ResultSet rs = statement.executeQuery();
      return new BarsCursor(connection, statement, rs);
    } catch (SQLException | RuntimeException exception) {
      try {
        statement.close();
      } catch (SQLException ignored) {
        // best effort
      }
      throw exception;
    }
  }

  static final class BarsCursor implements AutoCloseable {
    private final Connection connection;
    private final PreparedStatement statement;
    private final ResultSet rs;
    private boolean closed;
    private boolean exhausted;
    private SnapshotBar next;

    BarsCursor(Connection connection, PreparedStatement statement, ResultSet rs) {
      this.connection = connection;
      this.statement = statement;
      this.rs = rs;
    }

    boolean advance() throws SQLException {
      if (closed) {
        return false;
      }
      if (!rs.next()) {
        exhausted = true;
        close();
        return false;
      }
      next = SnapshotBarMapper.map(rs);
      return true;
    }

    SnapshotBar next() {
      return next;
    }

    boolean closed() {
      return closed;
    }

    boolean exhausted() {
      return exhausted;
    }

    @Override
    public void close() {
      if (closed) {
        return;
      }
      closed = true;
      try {
        rs.close();
      } catch (SQLException ignored) {
        // best effort
      }
      try {
        statement.close();
      } catch (SQLException ignored) {
        // best effort
      }
      try {
        connection.close();
      } catch (SQLException ignored) {
        // best effort
      }
    }
  }
}
