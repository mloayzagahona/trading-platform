package com.melg.trading.app.marketdata;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** JDBC adapter over the migrator-owned V003 controlled M1 staging interface. */
final class ControlledM1StageSql {

  void lock(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT pg_advisory_xact_lock(hashtextextended((?::uuid)::text, 0))")) {
      statement.setString(1, uuid);
      statement.execute();
    }
  }

  String state(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.m1_state(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rows = statement.executeQuery()) {
        return rows.next() ? rows.getString(1) : null;
      }
    }
  }

  Evidence evidence(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT row_count, metadata_count, attestation_count,"
                + " metadata_source_identity, metadata_schema_version, metadata_logical_digest,"
                + " metadata_frozen_metadata::text, metadata_coverage::text,"
                + " attestation_schema_version, attestation_logical_digest,"
                + " attestation_row_count, attestation_coverage::text"
                + " FROM market_data.m1_evidence(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rows = statement.executeQuery()) {
        if (!rows.next()) {
          throw new SQLException("controlled evidence query returned no row");
        }
        Object attestationRowCount = rows.getObject("attestation_row_count");
        return new Evidence(
            rows.getLong("row_count"),
            rows.getLong("metadata_count"),
            rows.getLong("attestation_count"),
            rows.getString("metadata_source_identity"),
            rows.getString("metadata_schema_version"),
            rows.getString("metadata_logical_digest"),
            rows.getString("metadata_frozen_metadata"),
            rows.getString("metadata_coverage"),
            rows.getString("attestation_schema_version"),
            rows.getString("attestation_logical_digest"),
            attestationRowCount == null ? null : ((Number) attestationRowCount).longValue(),
            rows.getString("attestation_coverage"));
      }
    }
  }

  List<MinuteBar> rows(Connection connection, String uuid) throws SQLException {
    List<MinuteBar> rows = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT contract_id, timeframe, bar_start, bar_end, open, high, low, close, volume,"
                + " dollar_volume, trade_count, source_bar_count, expected_trading_minutes,"
                + " observed_minutes, verified_no_trade_minutes, quality, source"
                + " FROM market_data.m1_rows(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet result = statement.executeQuery()) {
        while (result.next()) {
          Object tradeCountValue = result.getObject("trade_count");
          rows.add(
              new MinuteBar(
                  result.getString("contract_id"),
                  Timeframe.fromLabel(result.getString("timeframe")),
                  result.getTimestamp("bar_start").toInstant(),
                  result.getTimestamp("bar_end").toInstant(),
                  result.getBigDecimal("open"),
                  result.getBigDecimal("high"),
                  result.getBigDecimal("low"),
                  result.getBigDecimal("close"),
                  result.getLong("volume"),
                  result.getBigDecimal("dollar_volume"),
                  tradeCountValue == null ? null : ((Number) tradeCountValue).longValue(),
                  result.getInt("source_bar_count"),
                  result.getInt("expected_trading_minutes"),
                  result.getInt("observed_minutes"),
                  result.getInt("verified_no_trade_minutes"),
                  Quality.valueOf(result.getString("quality")),
                  result.getString("source")));
        }
      }
    }
    return rows;
  }

  void begin(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.m1_begin(?::uuid)")) {
      statement.setString(1, uuid);
      statement.execute();
    }
  }

  void apply(Connection connection, String uuid, String metadataJson, String attestationJson)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.m1_apply(?::uuid, ?::jsonb, ?::jsonb)")) {
      statement.setString(1, uuid);
      statement.setString(2, metadataJson);
      statement.setString(3, attestationJson);
      statement.execute();
    }
  }

  void quarantine(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT market_data.m1_quarantine(?::uuid)")) {
      statement.setString(1, uuid);
      statement.execute();
    }
  }

  record Evidence(
      long rowCount,
      long metadataCount,
      long attestationCount,
      String metadataSourceIdentity,
      String metadataSchemaVersion,
      String metadataLogicalDigest,
      String metadataFrozenMetadata,
      String metadataCoverage,
      String attestationSchemaVersion,
      String attestationLogicalDigest,
      Long attestationRowCount,
      String attestationCoverage) {}
}
