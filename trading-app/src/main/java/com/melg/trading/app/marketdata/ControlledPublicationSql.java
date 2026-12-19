package com.melg.trading.app.marketdata;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** JDBC adapter over the migrator-owned V006 snapshot publication interface. */
final class ControlledPublicationSql {
  Status status(Connection connection, String profileId, String uuid) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT current_dataset_id, candidate_state, committed_evidence, content_digest"
                + " FROM market_data.publication_status(?, ?::uuid)")) {
      statement.setString(1, profileId);
      statement.setString(2, uuid);
      try (ResultSet rs = statement.executeQuery()) {
        if (!rs.next()) {
          return new Status(null, null, false, null);
        }
        Object current = rs.getObject("current_dataset_id");
        return new Status(
            current == null ? null : current.toString(),
            rs.getString("candidate_state"),
            rs.getBoolean("committed_evidence"),
            rs.getString("content_digest"));
      }
    }
  }

  void publish(
      Connection connection, String profileId, String uuid, String priorUuid, String evidenceJson)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT market_data.publish_snapshot(?, ?::uuid, ?::uuid, ?::jsonb)")) {
      statement.setString(1, profileId);
      statement.setString(2, uuid);
      statement.setString(3, priorUuid);
      statement.setString(4, evidenceJson);
      statement.execute();
    }
  }

  record Status(
      String currentDatasetId,
      String candidateState,
      boolean committedEvidence,
      String contentDigest) {}
}
