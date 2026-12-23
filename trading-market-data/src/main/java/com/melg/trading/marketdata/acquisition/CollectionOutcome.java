package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.StagingResult;

/**
 * Collection status and the unchanged staging result, when staging was attempted. The trailing
 * {@code aggregateParityDigest} is nullable: it carries the seven-frame parity digest attached by
 * the post-staging aggregate-parity seam, and stays null until that seam succeeds.
 */
public record CollectionOutcome(
    AcquisitionLifecycle state,
    String category,
    String reason,
    DatasetId datasetId,
    String canonicalDigest,
    StagingResult staging,
    String aggregateParityDigest) {

  /** Returns a copy of this outcome carrying {@code aggregateParityDigest}. */
  public CollectionOutcome withAggregateParityDigest(String aggregateParityDigest) {
    return new CollectionOutcome(
        state, category, reason, datasetId, canonicalDigest, staging, aggregateParityDigest);
  }
}
