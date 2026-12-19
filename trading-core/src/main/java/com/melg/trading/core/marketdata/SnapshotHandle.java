package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.stream.Stream;

/** Closeable handle pinned to one published generation. */
public interface SnapshotHandle extends AutoCloseable {
  DatasetId id();

  SnapshotMetadata metadata();

  Stream<SnapshotBar> find(
      String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive);

  @Override
  void close();
}
