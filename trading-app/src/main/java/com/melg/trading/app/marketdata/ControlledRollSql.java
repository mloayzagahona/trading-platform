package com.melg.trading.app.marketdata;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** JDBC adapter over the migrator-owned V005 roll/eligibility preparation interface. */
final class ControlledRollSql {
  List<CalendarRow> calendars(Connection connection, String uuid) throws SQLException {
    List<CalendarRow> rows = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT root, version, digest, zone, days::text FROM market_data.roll_calendar(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        while (rs.next()) {
          rows.add(
              new CalendarRow(
                  rs.getString("root"),
                  rs.getString("version"),
                  rs.getString("digest"),
                  rs.getString("zone"),
                  rs.getString("days")));
        }
      }
    }
    return rows;
  }

  void prepare(
      Connection connection,
      String uuid,
      String policyJson,
      String decisionsJson,
      String projectionJson)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT market_data.roll_prepare(?::uuid, ?::jsonb, ?::jsonb, ?::jsonb)")) {
      statement.setString(1, uuid);
      statement.setString(2, policyJson);
      statement.setString(3, decisionsJson);
      statement.setString(4, projectionJson);
      statement.execute();
    }
  }

  void attest(
      Connection connection,
      String uuid,
      String schemaVersion,
      String policyVersion,
      String policyDigest,
      String mappingDigest,
      Instant closedThrough,
      String decisionsDigest,
      String projectionDigest,
      String rollAttestationDigest)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT market_data.roll_attest(" + "?::uuid, ?, ?, ?, ?, ?::timestamptz, ?, ?, ?)")) {
      statement.setString(1, uuid);
      statement.setString(2, schemaVersion);
      statement.setString(3, policyVersion);
      statement.setString(4, policyDigest);
      statement.setString(5, mappingDigest);
      statement.setString(6, closedThrough.toString());
      statement.setString(7, decisionsDigest);
      statement.setString(8, projectionDigest);
      statement.setString(9, rollAttestationDigest);
      statement.execute();
    }
  }

  Optional<RollAttestationRow> attestation(Connection connection, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT schema_version, policy_version, policy_digest, mapping_digest,"
                + " closed_through, decisions_digest, projection_digest,"
                + " roll_attestation_digest"
                + " FROM market_data.roll_attestation_row(?::uuid)")) {
      statement.setString(1, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(
            new RollAttestationRow(
                rs.getString("schema_version"),
                rs.getString("policy_version"),
                rs.getString("policy_digest"),
                rs.getString("mapping_digest"),
                rs.getTimestamp("closed_through").toInstant(),
                rs.getString("decisions_digest"),
                rs.getString("projection_digest"),
                rs.getString("roll_attestation_digest")));
      }
    }
  }

  record CalendarRow(String root, String version, String digest, String zone, String days) {}

  record RollAttestationRow(
      String schemaVersion,
      String policyVersion,
      String policyDigest,
      String mappingDigest,
      Instant closedThrough,
      String decisionsDigest,
      String projectionDigest,
      String rollAttestationDigest) {}
}
