package com.melg.trading.core.marketdata;

/** Internal port for atomic, profile-scoped snapshot publication. */
public interface SnapshotPublisher {
  DatasetId publish(String profileId, StagedDataset staged, PublicationEvidence evidence);
}
