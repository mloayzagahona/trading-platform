package com.melg.trading.core.marketdata;

@FunctionalInterface
public interface RevocationGate {
  RevocationGate NONE = datasetId -> {};

  void requireActive(DatasetId datasetId);

  default void requireReadable(DatasetId datasetId) {
    try {
      requireActive(datasetId);
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "snapshot access suspended");
    }
  }
}
