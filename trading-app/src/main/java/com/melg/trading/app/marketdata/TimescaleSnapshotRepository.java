package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/** TimescaleDB published-only snapshot repository with pinned handles and REPLAY gating. */
public final class TimescaleSnapshotRepository implements SnapshotRepository {
  private final DataSource source;
  private final SnapshotAccess access;
  private final RevocationGate revocations;
  private final ControlledSnapshotSql sql = new ControlledSnapshotSql();

  public TimescaleSnapshotRepository(DataSource source, SnapshotAccess access) {
    this(source, access, RevocationGate.NONE);
  }

  public TimescaleSnapshotRepository(
      DataSource source, SnapshotAccess access, RevocationGate revocations) {
    this.source = Objects.requireNonNull(source, "source");
    this.access = Objects.requireNonNull(access, "access");
    this.revocations = Objects.requireNonNull(revocations, "revocations");
  }

  @Override
  public SnapshotHandle openCurrent(String profileId) {
    if (profileId == null || profileId.isBlank()) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    try {
      access.requireProfile(profileId);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY profile authorization denied");
    }
    String resolved;
    try (Connection connection = source.getConnection()) {
      resolved = sql.currentSnapshotId(connection, profileId);
    } catch (SQLException exception) {
      throw ControlledSnapshotSql.readFailure(exception, "snapshot pointer unavailable");
    }
    if (resolved == null || resolved.isBlank()) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile has no current snapshot");
    }
    DatasetId id = new DatasetId(resolved);
    AccessScope pinScope;
    try {
      pinScope = access.requireDataset(AccessScope.Operation.REPLAY, id);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    if (pinScope == null) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    return openAuthorized(id);
  }

  @Override
  public SnapshotHandle open(DatasetId id) {
    if (id == null || id.value() == null || id.value().isBlank()) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot identity is missing");
    }
    try {
      access.requireDataset(AccessScope.Operation.REPLAY, id);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    return openAuthorized(id);
  }

  private SnapshotHandle openAuthorized(DatasetId id) {
    revocations.requireReadable(id);
    SnapshotMetadata metadata;
    try (Connection connection = source.getConnection()) {
      String json = sql.metadataJson(connection, id.value());
      if (json == null || json.isBlank()) {
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot is not published");
      }
      try {
        metadata = SnapshotMetadataCodec.decode(json);
      } catch (RuntimeException exception) {
        throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot metadata is corrupt");
      }
    } catch (SQLException exception) {
      throw mapSql(exception);
    }
    revocations.requireReadable(id);
    return new TimescaleSnapshotHandle(source, id, metadata, revocations);
  }

  private static SnapshotException mapSql(SQLException exception) {
    String state = exception.getSQLState();
    if ("MD004".equals(state)) {
      return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot publication evidence corrupt");
    }
    if ("MD005".equals(state)) {
      return new SnapshotException("MD_RANGE_INVALID", "snapshot range invalid");
    }
    if ("MD002".equals(state)) {
      return new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot unavailable");
    }
    return ControlledSnapshotSql.readFailure(exception, "snapshot read unavailable");
  }
}
