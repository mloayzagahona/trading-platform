package com.melg.trading.app.marketdata;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** JDBC adapter over the migrator-owned V004 aggregate preparation interface. */
final class ControlledAggregateSql {
  void prepare(
      Connection connection,
      String uuid,
      String calendarsJson,
      String definitionsJson,
      String membershipsJson,
      Instant closedThrough)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT market_data.aggregate_prepare("
                + "?::uuid, ?::jsonb, ?::jsonb, ?::jsonb, ?::timestamptz)")) {
      statement.setString(1, uuid);
      statement.setString(2, calendarsJson);
      statement.setString(3, definitionsJson);
      statement.setString(4, membershipsJson);
      statement.setString(5, closedThrough.toString());
      statement.execute();
    }
  }

  List<Row> rows(Connection connection, String uuid) throws SQLException {
    return AggregateRowReader.read(connection, uuid);
  }

  Optional<Attestation> attestation(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT schema_version, closed_through, mapping_digest, parity_digest"
                + " FROM market_data.aggregate_attestation(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(
            new Attestation(
                rs.getString("schema_version"),
                rs.getTimestamp("closed_through").toInstant(),
                rs.getString("mapping_digest"),
                rs.getString("parity_digest")));
      }
    }
  }

  void attest(
      Connection connection,
      String uuid,
      String schemaVersion,
      Instant closedThrough,
      String mappingDigest,
      String parityDigest)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT market_data.aggregate_attest(" + "?::uuid, ?, ?::timestamptz, ?, ?)")) {
      statement.setString(1, uuid);
      statement.setString(2, schemaVersion);
      statement.setString(3, closedThrough.toString());
      statement.setString(4, mappingDigest);
      statement.setString(5, parityDigest);
      statement.execute();
    }
  }

  record Attestation(
      String schemaVersion, Instant closedThrough, String mappingDigest, String parityDigest) {}

  static final class Row {
    String contractId;
    String frame;
    Instant bucketStart;
    String root;
    Instant scheduledStart;
    Instant scheduledEnd;
    Instant actualEnd;
    LocalDate tradingDate;
    LocalDate weekMonday;
    boolean partialRange;
    boolean truncated;
    boolean hasCandle;
    Instant barEnd;
    Instant availability;
    BigDecimal open;
    BigDecimal high;
    BigDecimal low;
    BigDecimal close;
    Long volume;
    BigDecimal dollarVolume;
    Long tradeCount;
    long expectedTradingMinutes;
    long observedMinutes;
    long verifiedNoTradeMinutes;
    long scheduledClosureMinutes;
    long unknownMinutes;
    String quality;

    Row() {}

    Row(Row other) {
      this.contractId = other.contractId;
      this.frame = other.frame;
      this.bucketStart = other.bucketStart;
      this.root = other.root;
      this.scheduledStart = other.scheduledStart;
      this.scheduledEnd = other.scheduledEnd;
      this.actualEnd = other.actualEnd;
      this.tradingDate = other.tradingDate;
      this.weekMonday = other.weekMonday;
      this.partialRange = other.partialRange;
      this.truncated = other.truncated;
      this.hasCandle = other.hasCandle;
      this.barEnd = other.barEnd;
      this.availability = other.availability;
      this.open = other.open;
      this.high = other.high;
      this.low = other.low;
      this.close = other.close;
      this.volume = other.volume;
      this.dollarVolume = other.dollarVolume;
      this.tradeCount = other.tradeCount;
      this.expectedTradingMinutes = other.expectedTradingMinutes;
      this.observedMinutes = other.observedMinutes;
      this.verifiedNoTradeMinutes = other.verifiedNoTradeMinutes;
      this.scheduledClosureMinutes = other.scheduledClosureMinutes;
      this.unknownMinutes = other.unknownMinutes;
      this.quality = other.quality;
    }
  }
}
