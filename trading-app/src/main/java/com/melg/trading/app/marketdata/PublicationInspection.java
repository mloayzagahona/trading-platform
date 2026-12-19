package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import java.sql.Connection;
import javax.sql.DataSource;

/** Read-only uncertain-commit inspection against authoritative publication state. */
final class PublicationInspection {
  private static final ControlledPublicationSql PUBLICATION_SQL = new ControlledPublicationSql();

  private PublicationInspection() {}

  static DatasetId inspect(
      DataSource source,
      String profileId,
      DatasetId candidateId,
      String contentDigest,
      Runnable beforeInspection) {
    try {
      beforeInspection.run();
      try (Connection connection = source.getConnection()) {
        ControlledPublicationSql.Status status =
            PUBLICATION_SQL.status(connection, profileId, candidateId.value());
        if (status.committedEvidence() && "PUBLISHED".equals(status.candidateState())) {
          if (contentDigest != null && contentDigest.equals(status.contentDigest())) {
            return candidateId;
          }
          throw new SnapshotException(
              "MD_PUBLICATION_CONFLICT", "committed publication evidence differs");
        }
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "publication outcome unavailable");
      }
    } catch (SnapshotException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "publication inspection unavailable");
    }
  }
}
