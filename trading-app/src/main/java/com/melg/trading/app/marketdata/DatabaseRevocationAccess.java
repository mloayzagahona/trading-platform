package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.core.marketdata.SnapshotException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import javax.sql.DataSource;

/** Invokes controlled revocation operations using the local writer role. */
public final class DatabaseRevocationAccess implements RevocationCoordinator.Access {
  private final DataSource writer;

  public DatabaseRevocationAccess(DataSource writer) {
    this.writer = Objects.requireNonNull(writer, "writer");
  }

  @Override
  public void suspend(RevocationScope scope, Instant effectiveAt) {
    boolean due =
        execute(
            "SELECT market_data.revoke_access(?::uuid, ?::timestamptz)",
            scope,
            Objects.requireNonNull(effectiveAt, "effectiveAt"));
    if (due && !execute("SELECT market_data.drain_revoked_readers(?::uuid)", scope, null)) {
      throw new SnapshotException(
          "DATA_ACCESS_DENIED", "database reader sessions require draining");
    }
  }

  public boolean restoreUnaffectedAccess(RevocationScope scope) {
    return execute("SELECT market_data.restore_reader_access(?::uuid)", scope, null);
  }

  private boolean execute(String sql, RevocationScope scope, Instant effectiveAt) {
    try (var connection = writer.getConnection();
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
