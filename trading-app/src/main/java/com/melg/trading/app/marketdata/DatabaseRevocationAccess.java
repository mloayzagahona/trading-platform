package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.core.marketdata.SnapshotException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import javax.sql.DataSource;

/** Invokes controlled revocation operations using the local writer role. */
public final class DatabaseRevocationAccess
    implements RevocationCoordinator.Access, RevocationCoordinator.RevocationLookup {
  private final DataSource database;

  public DatabaseRevocationAccess(DataSource database) {
    this.database = Objects.requireNonNull(database, "database");
  }

  @Override
  public boolean isRevoked(DatasetId datasetId) {
    try (var connection = database.getConnection();
        var statement =
            connection.prepareStatement("SELECT market_data.dataset_suspended(?::uuid)")) {
      statement.setString(1, datasetId.value());
      try (var result = statement.executeQuery()) {
        if (!result.next()) {
          throw unavailable();
        }
        return result.getBoolean(1);
      }
    } catch (SQLException exception) {
      throw unavailable();
    }
  }

  @Override
  public void suspend(RevocationScope scope, Instant effectiveAt) {
    boolean drained =
        execute(
            "SELECT market_data.revoke_access(?::uuid, ?::timestamptz)",
            scope,
            Objects.requireNonNull(effectiveAt, "effectiveAt"));
    if (!drained) {
      throw new SnapshotException(
          "DATA_ACCESS_DENIED", "database reader sessions require draining before restoration");
    }
  }

  /** Restores shared reader-role login after draining; never clears a dataset revocation. */
  public boolean restoreUnaffectedAccess(RevocationScope scope) {
    return execute("SELECT market_data.restore_reader_access(?::uuid)", scope, null);
  }

  private boolean execute(String sql, RevocationScope scope, Instant effectiveAt) {
    try (var connection = database.getConnection();
        var statement = connection.prepareStatement(sql)) {
      statement.setString(1, scope.datasetId().value());
      if (effectiveAt != null) {
        statement.setObject(2, effectiveAt.atOffset(ZoneOffset.UTC));
      }
      connection.setAutoCommit(false);
      boolean value;
      try (var result = statement.executeQuery()) {
        if (!result.next()) {
          throw unavailable();
        }
        value = result.getBoolean(1);
      }
      connection.commit();
      return value;
    } catch (SQLException exception) {
      throw unavailable();
    }
  }

  private static SnapshotException unavailable() {
    return new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "database revocation unavailable");
  }
}
