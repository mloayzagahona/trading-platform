package com.melg.trading.app.marketdata;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Reads and maps V004 aggregate rows from the controlled interface. */
final class AggregateRowReader {
  private AggregateRowReader() {}

  static List<ControlledAggregateSql.Row> read(Connection connection, String uuid)
      throws SQLException {
    List<ControlledAggregateSql.Row> rows = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            SELECT contract_id, frame, bucket_start, root, scheduled_start, scheduled_end,
                   actual_end, trading_date, week_monday, partial_range, truncated, has_candle,
                   bar_end, availability, open, high, low, close, volume, dollar_volume,
                   trade_count, expected_trading_minutes, observed_minutes,
                   verified_no_trade_minutes, scheduled_closure_minutes, unknown_minutes,
                   quality
            FROM market_data.aggregate_rows(?::uuid)
            """)) {
      statement.setString(1, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        while (rs.next()) {
          ControlledAggregateSql.Row row = new ControlledAggregateSql.Row();
          row.contractId = rs.getString("contract_id");
          row.frame = rs.getString("frame");
          row.bucketStart = rs.getTimestamp("bucket_start").toInstant();
          row.root = rs.getString("root");
          row.scheduledStart = rs.getTimestamp("scheduled_start").toInstant();
          row.scheduledEnd = rs.getTimestamp("scheduled_end").toInstant();
          row.actualEnd = rs.getTimestamp("actual_end").toInstant();
          row.tradingDate = rs.getObject("trading_date", LocalDate.class);
          row.weekMonday = rs.getObject("week_monday", LocalDate.class);
          row.partialRange = rs.getBoolean("partial_range");
          row.truncated = rs.getBoolean("truncated");
          row.hasCandle = rs.getBoolean("has_candle");
          row.barEnd = instant(rs.getTimestamp("bar_end"));
          row.availability = instant(rs.getTimestamp("availability"));
          row.open = rs.getBigDecimal("open");
          row.high = rs.getBigDecimal("high");
          row.low = rs.getBigDecimal("low");
          row.close = rs.getBigDecimal("close");
          row.volume = nullableLong(rs.getObject("volume"));
          row.dollarVolume = rs.getBigDecimal("dollar_volume");
          row.tradeCount = nullableLong(rs.getObject("trade_count"));
          row.expectedTradingMinutes = rs.getLong("expected_trading_minutes");
          row.observedMinutes = rs.getLong("observed_minutes");
          row.verifiedNoTradeMinutes = rs.getLong("verified_no_trade_minutes");
          row.scheduledClosureMinutes = rs.getLong("scheduled_closure_minutes");
          row.unknownMinutes = rs.getLong("unknown_minutes");
          row.quality = rs.getString("quality");
          rows.add(row);
        }
      }
    }
    return rows;
  }

  private static Instant instant(java.sql.Timestamp timestamp) {
    return timestamp == null ? null : timestamp.toInstant();
  }

  private static Long nullableLong(Object value) {
    return value == null ? null : ((Number) value).longValue();
  }
}
