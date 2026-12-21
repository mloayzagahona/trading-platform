package com.melg.trading.core.marketdata;

import java.util.Objects;

public record RevocationScope(DatasetId datasetId) {
  public RevocationScope {
    Objects.requireNonNull(datasetId, "datasetId");
  }
}
