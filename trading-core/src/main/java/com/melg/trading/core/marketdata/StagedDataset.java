package com.melg.trading.core.marketdata;

import java.util.Objects;

/**
 * A verified, committed staging outcome for one dataset ID. Present only when the dataset is
 * staged.
 */
public record StagedDataset(DatasetId id, String digest, CoverageAssessment coverage) {
  public StagedDataset {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(digest, "digest");
    Objects.requireNonNull(coverage, "coverage");
    if (digest.isBlank()) {
      throw new IllegalArgumentException("digest must not be blank");
    }
  }
}
