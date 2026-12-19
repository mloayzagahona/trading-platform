package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.StagingResult;

/** Collection status and the unchanged staging result, when staging was attempted. */
public record CollectionOutcome(
    AcquisitionLifecycle state,
    String category,
    String reason,
    DatasetId datasetId,
    String canonicalDigest,
    StagingResult staging) {}
