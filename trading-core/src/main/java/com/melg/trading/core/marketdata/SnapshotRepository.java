package com.melg.trading.core.marketdata;

/** Internal port for opening pinned published snapshots. */
public interface SnapshotRepository {
  SnapshotHandle openCurrent(String profileId);

  SnapshotHandle open(DatasetId id);
}
