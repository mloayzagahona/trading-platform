package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import javax.sql.DataSource;

/** Pinned snapshot handle with lazy JDBC range streams and owned cursor cleanup. */
final class TimescaleSnapshotHandle implements SnapshotHandle {
  private final DataSource source;
  private final DatasetId id;
  private final SnapshotMetadata metadata;
  private final RevocationGate revocations;
  private final Set<ControlledSnapshotSql.BarsCursor> cursors = ConcurrentHashMap.newKeySet();
  private final Object stateLock = new Object();
  private final ControlledSnapshotSql sql = new ControlledSnapshotSql();
  private volatile boolean closed;

  TimescaleSnapshotHandle(
      DataSource source, DatasetId id, SnapshotMetadata metadata, RevocationGate revocations) {
    this.revocations = revocations;
    this.source = source;
    this.id = id;
    this.metadata = metadata;
  }

  @Override
  public DatasetId id() {
    return id;
  }

  @Override
  public SnapshotMetadata metadata() {
    requireReadable();
    return metadata;
  }

  @Override
  public Stream<SnapshotBar> find(
      String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive) {
    if (closed) {
      throw new SnapshotException("MD_RANGE_INVALID", "snapshot handle is closed");
    }
    if (contractId == null
        || contractId.isBlank()
        || frame == null
        || startInclusive == null
        || endExclusive == null
        || !startInclusive.isBefore(endExclusive)) {
      throw new SnapshotException("MD_RANGE_INVALID", "snapshot range is invalid");
    }
    requireReadable();
    boolean knownContract =
        metadata.contracts().stream()
            .anyMatch(contract -> contract.contractId().equals(contractId));
    if (!knownContract) {
      throw new SnapshotException("MD_RANGE_INVALID", "contract is not in this snapshot");
    }
    ControlledSnapshotSql.BarsCursor cursor;
    Connection connection = null;
    try {
      connection = source.getConnection();
      cursor = sql.bars(connection, id.value(), contractId, frame, startInclusive, endExclusive);
    } catch (SQLException exception) {
      closeQuietly(connection);
      throw ControlledSnapshotSql.readFailure(exception, "snapshot range read failed");
    } catch (RuntimeException exception) {
      closeQuietly(connection);
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot range read failed");
    }
    synchronized (stateLock) {
      if (closed) {
        cursor.close();
        throw new SnapshotException("MD_RANGE_INVALID", "snapshot handle is closed");
      }
      cursors.add(cursor);
    }
    Spliterator<SnapshotBar> spliterator =
        new SnapshotBarSpliterator(
            cursor,
            () -> closed,
            this::requireReadable,
            this::closeCursor,
            () -> cursors.remove(cursor));
    return StreamSupport.stream(spliterator, false).onClose(() -> closeCursor(cursor));
  }

  @Override
  public void close() {
    ControlledSnapshotSql.BarsCursor[] snapshot;
    synchronized (stateLock) {
      closed = true;
      snapshot = cursors.toArray(new ControlledSnapshotSql.BarsCursor[0]);
    }
    for (ControlledSnapshotSql.BarsCursor cursor : snapshot) {
      closeCursor(cursor);
    }
  }

  private void requireReadable() {
    revocations.requireReadable(id);
  }

  private void closeCursor(ControlledSnapshotSql.BarsCursor cursor) {
    synchronized (stateLock) {
      cursors.remove(cursor);
    }
    cursor.close();
  }

  private static void closeQuietly(Connection connection) {
    if (connection == null) {
      return;
    }
    try {
      connection.close();
    } catch (SQLException ignored) {
      // best effort
    }
  }
}
