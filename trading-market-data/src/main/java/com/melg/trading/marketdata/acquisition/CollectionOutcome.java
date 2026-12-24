package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.StagingResult;

/**
 * Collection status and the unchanged staging result, when staging was attempted. The trailing
 * {@code aggregateParityDigest} is nullable: it carries the seven-frame parity digest attached by
 * the post-staging aggregate-parity seam, and stays null until that seam succeeds. The trailing
 * {@code publishedDatasetId} is nullable: it carries the published dataset identity once the
 * publication seam succeeds, at which point the state becomes {@link
 * AcquisitionLifecycle#PUBLISHED} and the staging and parity evidence is retained.
 */
public record CollectionOutcome(
    AcquisitionLifecycle state,
    String category,
    String reason,
    DatasetId datasetId,
    String canonicalDigest,
    StagingResult staging,
    String aggregateParityDigest,
    DatasetId publishedDatasetId) {

  /** Returns a copy of this outcome carrying {@code aggregateParityDigest}. */
  public CollectionOutcome withAggregateParityDigest(String aggregateParityDigest) {
    return new CollectionOutcome(
        state,
        category,
        reason,
        datasetId,
        canonicalDigest,
        staging,
        aggregateParityDigest,
        publishedDatasetId);
  }

  /**
   * Returns a copy of this outcome in the published state, carrying {@code publishedDatasetId} and
   * retaining the staging and parity evidence.
   */
  public CollectionOutcome withPublishedDatasetId(DatasetId publishedDatasetId) {
    return new CollectionOutcome(
        AcquisitionLifecycle.PUBLISHED,
        null,
        null,
        datasetId,
        canonicalDigest,
        staging,
        aggregateParityDigest,
        publishedDatasetId);
  }
}
